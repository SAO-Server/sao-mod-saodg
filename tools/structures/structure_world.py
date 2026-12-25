"""Create an offline flat authoring world and export mapped structures from it.

Run `python tools/structures/structure_world.py --help`. Only NEW output directories are used.
"""
from __future__ import annotations

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))


import argparse
from collections import defaultdict
from contextlib import contextmanager
from datetime import datetime
import hashlib
import json
from pathlib import Path
import re
import tempfile

from tools.structures.nbt_world import (AIR_NAMES, DATA_VERSION, WorldReader, make_chunk, read_structure,
                       write_level, write_region, write_structure, xyz, dimension_directory)

ROOT = Path(__file__).resolve().parents[2]
IDENTIFIER = re.compile(r'[a-z0-9][a-z0-9_-]*\Z')
MAX_CHUNKS = 4096


def read_json(path):
    return json.loads(Path(path).read_text(encoding='utf-8-sig'))


def write_json(path, value):
    with Path(path).open('w', encoding='utf-8') as stream:
        json.dump(value, stream, ensure_ascii=False, indent=2)
        stream.write('\n')


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def identifier(value):
    if not isinstance(value, str) or not IDENTIFIER.fullmatch(value):
        raise ValueError(f'Invalid identifier {value!r}; use lowercase letters, digits, _ or -')
    return value


@contextmanager
def new_directory(output):
    """Stage writes; never merge into or overwrite a previous result."""
    output = Path(output).resolve()
    if output.exists():
        raise ValueError(f'Output already exists; choose a new version directory: {output}')
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='.nbt-world-', dir=output.parent) as temp:
        stage = Path(temp) / 'result'
        stage.mkdir()
        yield stage
        stage.rename(output)


def bounds(part):
    lo = xyz(part['world_origin'], 'world_origin')
    size = xyz(part['size'], 'size')
    if any(not 1 <= v <= 48 for v in size):
        raise ValueError('Every part axis must be 1..48')
    hi = tuple(lo[i] + size[i] for i in range(3))
    if lo[1] < -64 or hi[1] > 320 or any(lo[i] < -29999984 or hi[i] > 29999984 for i in (0, 2)):
        raise ValueError('Part exceeds overworld build limits')
    return lo, hi


def validate_map(mapping):
    if mapping.get('format_version') != 1 or mapping.get('data_version') != DATA_VERSION:
        raise ValueError('Unsupported structure map format/version')
    dimension_directory(Path('.'), mapping.get('dimension'))
    parts = mapping['parts']
    if not parts:
        raise ValueError('Map must contain at least one part')
    keys = set()
    for i, part in enumerate(parts):
        key = identifier(part['structure_id']), identifier(part['id'])
        if key in keys:
            raise ValueError(f'Duplicate structure/part ID: {key}')
        keys.add(key)
        xyz(part['offset'], 'offset')
        lo, hi = bounds(part)
        walls = [xyz(p, 'wall mask') for p in part.get('wall_positions', [])]
        if len(set(walls)) != len(walls) or any(
                any(not 0 <= p[a] < part['size'][a] for a in range(3)) for p in walls):
            raise ValueError('Duplicate/out-of-bounds wall mask')
        if type(part['layered']) is not bool or (not part['layered'] and walls):
            raise ValueError('Invalid layer declaration')
        for other in parts[:i]:
            other_lo, other_hi = bounds(other)
            if all(lo[a] < other_hi[a] and other_lo[a] < hi[a] for a in range(3)):
                raise ValueError(f'Overlapping mapped volumes: {key} and {other["id"]}')


def load_layout(layout, base, keep_blocks=True, progress=None):
    if layout.get('format_version') != 1:
        raise ValueError('Layout requires format_version=1')
    parts = []
    structures = set()
    for structure in layout['structures']:
        sid = identifier(structure['id'])
        if sid in structures:
            raise ValueError(f'Duplicate structure ID {sid}')
        structures.add(sid)
        origin = xyz(structure['origin'], 'origin')
        if not structure['parts']:
            raise ValueError(f'{sid}: missing parts')
        for spec in structure['parts']:
            pid = identifier(spec['id'])
            offset = xyz(spec['offset'], 'offset')
            layered = 'body_template' in spec or 'wall_template' in spec
            if layered and ('template' in spec or not {'body_template', 'wall_template'} <= spec.keys()):
                raise ValueError('Specify template OR both body_template and wall_template')
            names = ['body_template', 'wall_template'] if layered else ['template']
            loaded = []
            sources = []
            for name in names:
                path = (base / spec[name]).resolve()
                loaded.append(read_structure(path))
                sources.append({'role': name, 'path': str(path), 'sha256': sha256(path)})
            size, blocks = loaded[0]
            walls = {}
            if layered:
                wall_size, walls = loaded[1]
                if wall_size != size or blocks.keys() & walls.keys():
                    raise ValueError(f'{sid}/{pid}: layer size mismatch or overlapping blocks')
                if any(v[0] in AIR_NAMES for v in [*blocks.values(), *walls.values()]):
                    raise ValueError('Authoring layers must contain only non-air blocks')
                blocks = {**blocks, **walls}
            part = {'structure_id': sid, 'id': pid, 'offset': list(offset),
                          'world_origin': [origin[i] + offset[i] for i in range(3)],
                          'size': list(size), 'layered': layered,
                          'wall_positions': [list(p) for p in sorted(walls)],
                          'sources': sources}
            if keep_blocks:
                part['blocks'] = blocks
            parts.append(part)
        if progress and len(structures) % 10 == 0:
            progress(f'Loaded {len(structures)}/{len(layout["structures"])} structures')
    mapping = {'format_version': 1, 'data_version': DATA_VERSION, 'dimension': 'minecraft:overworld',
               'coordinate_space': 'explicit_offsets_no_runtime_seam_expansion',
               'parts': parts}
    validate_map(mapping)
    return mapping


def reload_part(part):
    """Load only the current region's sources, checking the captured input hashes."""
    blocks = {}
    for source in part['sources']:
        if sha256(source['path']) != source['sha256']:
            raise ValueError(f'Source changed during world generation: {source["path"]}')
        size, layer = read_structure(source['path'])
        if list(size) != part['size'] or blocks.keys() & layer.keys():
            raise ValueError('Reloaded structure size/layers changed')
        blocks.update(layer)
    return {**part, 'blocks': blocks}


def create_world(layout, base, output, max_chunks=MAX_CHUNKS, progress=None):
    mapping = load_layout(layout, Path(base), keep_blocks=False, progress=progress)
    parts = mapping['parts']
    minimum_x = min(p['world_origin'][0] for p in parts)
    minimum_z = min(p['world_origin'][2] for p in parts)
    spawn = [minimum_x - 4, 64, minimum_z - 4]
    chunks = {(spawn[0] // 16, spawn[2] // 16)}
    for part in parts:
        lo, hi = bounds(part)
        # A one-chunk flat margin around each actual part, without filling sparse missing cells.
        x0, x1 = lo[0] // 16 - 1, (hi[0] - 1) // 16 + 1
        z0, z1 = lo[2] // 16 - 1, (hi[2] - 1) // 16 + 1
        chunks.update((x, z) for x in range(x0, x1 + 1) for z in range(z0, z1 + 1))
    if type(max_chunks) is not int or max_chunks < 1:
        raise ValueError('max_chunks must be a positive integer')
    if len(chunks) > max_chunks:
        raise ValueError(f'Layout exceeds {max_chunks} generated chunks; increase --max-chunks for a large gallery')
    grouped = defaultdict(dict)
    for cx, cz in sorted(chunks):
        grouped[cx // 32, cz // 32][cx, cz] = None
    with new_directory(output) as stage:
        (stage / 'region').mkdir()
        write_level(stage / 'level.dat', layout.get('name', 'NBT 结构制作'), spawn)
        for (rx, rz), chunk_group in grouped.items():
            region_parts = [reload_part(p) for p in parts if p['world_origin'][0] < (rx + 1) * 512
                            and p['world_origin'][0] + p['size'][0] > rx * 512
                            and p['world_origin'][2] < (rz + 1) * 512
                            and p['world_origin'][2] + p['size'][2] > rz * 512]
            for cx, cz in chunk_group:
                relevant = [p for p in region_parts if p['world_origin'][0] < (cx + 1) * 16
                            and p['world_origin'][0] + p['size'][0] > cx * 16
                            and p['world_origin'][2] < (cz + 1) * 16
                            and p['world_origin'][2] + p['size'][2] > cz * 16]
                chunk_group[cx, cz] = make_chunk(cx, cz, relevant)
            write_region(stage / 'region' / f'r.{rx}.{rz}.mca', chunk_group)
            chunk_group.clear()
            del region_parts
            if progress:
                progress(f'Wrote region {rx},{rz} ({len(chunks)} total chunks)')
        # Read the saved MCA and compare every voxel, including explicit/default air.
        reader = WorldReader(stage)
        for index, part in enumerate(parts, 1):
            source = reload_part(part)
            if reader.extract(part['world_origin'], part['size']) != source['blocks']:
                raise ValueError(f'World readback mismatch: {part["structure_id"]}/{part["id"]}')
            if progress and index % 25 == 0:
                progress(f'Verified {index}/{len(parts)} parts')
        saved_map = {**mapping, 'spawn': spawn,
                     'parts': [{k: v for k, v in p.items() if k != 'blocks'} for p in parts],
                     'wall_policy': 'Original wall coordinates retained; newly occupied coordinates become body'}
        write_json(stage / 'structure_map.json', saved_map)
        write_json(stage / 'validation.json', {
            'data_version': DATA_VERSION, 'parts': len(parts), 'chunks': len(chunks),
            'all_mapped_voxels_readback_equal': True, 'spawn': spawn,
            'not_run': ['Minecraft loading/lighting', 'sealing', 'ports', 'player collision/routes',
                        '33/49-stride runtime seams', 'multiplayer'],
        })
    return Path(output).resolve()


def export_world(world, output, map_path=None, structure_ids=None, dimension=None):
    world, output = Path(world).resolve(), Path(output).resolve()
    if output == world or world in output.parents:
        raise ValueError('Export output must be outside the source world')
    mapping_path = (Path(map_path).resolve() if map_path else
                    dimension_directory(world, dimension or 'minecraft:overworld') / 'structure_map.json')
    mapping = read_json(mapping_path)
    validate_map(mapping)
    if dimension is not None and dimension != mapping['dimension']:
        raise ValueError('Requested dimension does not match the structure map')
    if structure_ids:
        selected = set(structure_ids)
        available = {p['structure_id'] for p in mapping['parts']}
        if selected - available:
            raise ValueError(f'Unknown structure IDs: {sorted(selected - available)}')
        mapping = {**mapping, 'parts': [p for p in mapping['parts'] if p['structure_id'] in selected]}
    reader = WorldReader(world, dimension=mapping['dimension'])
    with new_directory(output) as stage:
        exported_layout = {'format_version': 1, 'name': '回导结构', 'structures': []}
        groups = {}
        exported = []
        for part in mapping['parts']:
            sid, pid = part['structure_id'], part['id']
            blocks = reader.extract(part['world_origin'], part['size'])
            relative = Path('runtime') / 'parts' / sid / f'{pid}.nbt'
            write_structure(stage / relative, part['size'], blocks)
            spec = {'id': pid, 'offset': part['offset'], 'template': relative.as_posix()}
            files = [relative.as_posix()]
            if part['layered']:
                mask = {tuple(p) for p in part['wall_positions']}
                wall = {p: v for p, v in blocks.items() if p in mask and v[0] not in AIR_NAMES}
                body = {p: v for p, v in blocks.items() if p not in wall and v[0] not in AIR_NAMES}
                # Preserve rare air variants in the runtime template, never in sparse authoring layers.
                for layer, values in [('body', body), ('walls', wall)]:
                    rel = Path('delivery') / sid / f'{pid}_{layer}.nbt'
                    write_structure(stage / rel, part['size'], values, sparse=True)
                    files.append(rel.as_posix())
                if {**body, **wall} != {p: v for p, v in blocks.items() if v[0] not in AIR_NAMES}:
                    raise ValueError('Layer reconstruction mismatch')
                spec.pop('template')
                spec['body_template'], spec['wall_template'] = files[1:]
            origin = [part['world_origin'][i] - part['offset'][i] for i in range(3)]
            if sid not in groups:
                groups[sid] = {'id': sid, 'origin': origin, 'parts': []}
                exported_layout['structures'].append(groups[sid])
            elif groups[sid]['origin'] != origin:
                raise ValueError(f'Inconsistent assembly origin in map for {sid}')
            groups[sid]['parts'].append(spec)
            exported.append({'structure_id': sid, 'id': pid, 'size': part['size'],
                             'world_origin': part['world_origin'], 'offset': part['offset'],
                             'files': [{'file': f, 'sha256': sha256(stage / f)} for f in files]})
        write_json(stage / 'layout.json', exported_layout)
        write_json(stage / 'coordinates.json', mapping)
        write_json(stage / 'validation.json', {
            'source_world': str(world), 'source_map_sha256': sha256(mapping_path),
            'source_dimension': mapping['dimension'],
            'parts': exported, 'structure_readback_equal': True,
            'layer_reconstruction_equal_for_non_air': True,
            'not_run': ['Minecraft loading', 'sealing', 'ports', 'player collision/routes',
                        '33/49-stride runtime seams', 'multiplayer'],
            'entities': 'World entities are not exported; mapped block entities are rejected',
            'wall_policy': mapping.get('wall_policy'),
        })
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)
    create = sub.add_parser('create', help='Create a new Java 1.20.1 flat world from structure NBT')
    source = create.add_mutually_exclusive_group(required=True)
    source.add_argument('--layout', type=Path, help='Layout JSON; template paths are relative to this file')
    source.add_argument('--template', type=Path, help='One complete structure NBT; for layers use --layout')
    create.add_argument('--origin', default='0,64,0', help='Single-template X,Y,Z (default: 0,64,0)')
    create.add_argument('--output', type=Path, help='NEW world directory (default: build/nbt_models/<name>/world)')
    create.add_argument('--max-chunks', type=int, default=MAX_CHUNKS,
                        help='Generated chunk budget; raise explicitly for a large gallery (default: 4096)')
    export = sub.add_parser('export', help='Read mapped boxes from an offline edited world into new NBT files')
    export.add_argument('--world', type=Path, required=True)
    export.add_argument('--map', type=Path, help='Default: <world>/structure_map.json')
    export.add_argument('--output', type=Path, help='NEW directory (default: beside world, exports/<timestamp>)')
    export.add_argument('--structure', action='append', help='Export only this structure ID; may be repeated')
    export.add_argument('--dimension', help='Dimension ID; defaults to the root map, or the dimension in --map')
    args = parser.parse_args()
    try:
        if args.command == 'create':
            if args.layout:
                layout, base = read_json(args.layout), args.layout.resolve().parent
                name = args.layout.stem
            else:
                name = args.template.stem
                origin = [int(v) for v in args.origin.split(',')]
                layout = {'format_version': 1, 'structures': [{'id': 'model', 'origin': list(xyz(origin)),
                          'parts': [{'id': 'p00', 'offset': [0, 0, 0],
                                     'template': str(args.template.resolve())}]}]}
                base = ROOT
            output = args.output or ROOT / 'build' / 'nbt_models' / name / 'world'
            result = create_world(layout, base, output, max_chunks=args.max_chunks,
                                  progress=lambda message: print(message, flush=True))
        else:
            stamp = datetime.now().strftime('%Y%m%d_%H%M%S')
            output = args.output or args.world.resolve().parent / 'exports' / stamp
            result = export_world(args.world, output, args.map, structure_ids=args.structure,
                                  dimension=args.dimension)
        print(json.dumps({'output': str(result), 'command': args.command}, ensure_ascii=False))
    except (ValueError, KeyError, TypeError, OSError, EOFError) as error:
        parser.exit(2, f'error: {error}\n')


if __name__ == '__main__':
    main()
