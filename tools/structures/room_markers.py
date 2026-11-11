"""Classify manual structure markers; export a manifest and optional cleaned NBT.

Dependency: python -m pip install nbtlib==2.0.4
See tools/structures/ROOM_MARKERS.md. Never modifies the input or live room definitions.
"""
import argparse
import hashlib
import json
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, nargs='?')
    parser.add_argument('--config', type=Path, default=Path(__file__).with_name('room_markers.json'))
    parser.add_argument('--legend', action='store_true')
    parser.add_argument('--output', type=Path, help='New output directory (must not exist)')
    parser.add_argument('--replace', action='store_true', help='Also export cleaned NBT')
    parser.add_argument('--offset', nargs=3, type=int, default=[0, 0, 0], metavar=('X', 'Y', 'Z'))
    args = parser.parse_args()
    config = json.loads(args.config.read_text(encoding='utf-8-sig'))
    if config['schema_version'] != 1:
        parser.error('Unsupported config schema')
    categories = config['categories']
    by_block = {}
    for key, entry in categories.items():
        if entry['block'] in by_block:
            parser.error('Duplicate marker block: ' + entry['block'])
        by_block[entry['block']] = key
        if not entry['block'].startswith('minecraft:') or ':' not in entry['replace']:
            parser.error('Use namespaced block IDs')
    if args.legend:
        for key, entry in categories.items():
            print(f"{key}: {entry['label']} | {entry['block']} -> {entry['replace']}")
            print(f"  /give @s {entry['block']} 64")
        return
    if not args.source or not args.output:
        parser.error('source and --output are required unless using --legend')
    if args.output.exists():
        parser.error('Output already exists; choose a new directory')
    import nbtlib
    structure = nbtlib.load(args.source)
    if 'palettes' in structure or 'palette' not in structure:
        parser.error('Only single-palette Java structures are supported')
    palette = structure['palette']
    size = [int(v) for v in structure['size']]
    groups = {key: [] for key in categories}
    seen = set()
    for block in structure['blocks']:
        pos = [int(v) for v in block['pos']]
        if len(pos) != 3 or any(v < 0 or v >= size[i] for i, v in enumerate(pos)) or tuple(pos) in seen:
            parser.error('Invalid or duplicate block position: ' + str(pos))
        seen.add(tuple(pos))
        state = int(block['state'])
        if not 0 <= state < len(palette):
            parser.error('Invalid palette index')
        key = by_block.get(str(palette[state]['Name']))
        if key is None:
            continue
        if 'nbt' in block:
            parser.error('Marker contains block entity data: ' + str(pos))
        groups[key].append([v + args.offset[i] for i, v in enumerate(pos)])
        if args.replace:
            target = nbtlib.Compound({'Name': nbtlib.String(categories[key]['replace'])})
            if target not in palette:
                palette.append(target)
            block['state'] = nbtlib.Int(palette.index(target))
            if categories[key].get('loot_table'):
                block['nbt'] = nbtlib.Compound({'id': nbtlib.String('minecraft:chest'),
                    'LootTable': nbtlib.String(categories[key]['loot_table'])})
    if len(groups.get('arrival', [])) > 1:
        parser.error('Only one arrival marker is allowed per input')
    for points in groups.values():
        points.sort()
    manifest = {
        'schema_version': 1, 'source': str(args.source.resolve()),
        'source_sha256': hashlib.sha256(args.source.read_bytes()).hexdigest(),
        'size': size, 'offset': args.offset, 'categories': categories, 'markers': groups,
        'room_fields': {field: groups[key] for field, key in
                        [('spawns', 'spawn'), ('secrets', 'secret'), ('controls', 'control')] if key in groups},
        'secret_clues': groups.get('clue', []),
        'loot_chests': groups.get('loot_chest', []),
        'pending_runtime': ['elite_spawn', 'boss_spawn', 'breakable_wall'],
    }
    if groups.get('arrival'):
        manifest['room_fields']['arrival'] = groups['arrival'][0]
    args.output.mkdir(parents=True)
    if args.replace:
        structure.save(args.output / 'cleaned.nbt', gzipped=True)
    (args.output / 'markers.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=4) + '\n', encoding='utf-8')
    print(json.dumps({key: len(points) for key, points in groups.items()}, ensure_ascii=False))
    print(args.output.resolve())


if __name__ == '__main__':
    main()
