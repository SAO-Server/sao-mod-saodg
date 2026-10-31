"""Package a flat authoring gallery as a NEW Java 1.20.1 server dimension overlay."""
from __future__ import annotations

if __package__ in (None, ''):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

import argparse
import gzip
import hashlib
import io
import json
from pathlib import Path
import shutil
import zlib
import zipfile

import nbtlib as nbt

from tools.structures.nbt_world import DATA_VERSION, dimension_directory, write_region
from tools.structures.structure_world import new_directory, read_json, sha256, validate_map, write_json

DEFAULT_DIMENSION = 'saodg_gallery:registered_buildings'
PACK_NAME = 'saodg_gallery_dimension'
FUNCTION_NS = 'saodg_gallery'


def region_chunks(path):
    data = path.read_bytes()
    if len(data) < 8192:
        raise ValueError(f'Truncated region: {path}')
    chunks = {}
    for slot in range(1024):
        location = data[slot * 4:slot * 4 + 4]
        offset, count = int.from_bytes(location[:3], 'big'), location[3]
        if not offset and not count:
            continue
        start = offset * 4096
        if offset < 2 or not count or start + count * 4096 > len(data):
            raise ValueError(f'Invalid region record: {path}')
        length = int.from_bytes(data[start:start + 4], 'big')
        if not 1 <= length <= count * 4096 - 4:
            raise ValueError(f'Invalid chunk length: {path}')
        kind = data[start + 4]
        if kind & 128:
            rx, rz = (int(v) for v in path.stem.split('.')[1:])
            cx, cz = rx * 32 + slot % 32, rz * 32 + slot // 32
            payload = (path.parent / f'c.{cx}.{cz}.mcc').read_bytes()
            kind &= 127
        else:
            payload = data[start + 5:start + 4 + length]
        if kind == 1:
            payload = gzip.decompress(payload)
        elif kind == 2:
            payload = zlib.decompress(payload)
        elif kind != 3:
            raise ValueError(f'Unsupported chunk compression {kind}')
        root = nbt.File.parse(io.BytesIO(payload))
        coords = int(root['xPos']), int(root['zPos'])
        rx, rz = (int(v) for v in path.stem.split('.')[1:])
        if coords != (rx * 32 + slot % 32, rz * 32 + slot // 32):
            raise ValueError(f'Chunk coordinate mismatch: {path}')
        if int(root['DataVersion']) != DATA_VERSION:
            raise ValueError('Only Java 1.20.1 chunks are supported')
        chunks[coords] = root
    return chunks


def block_states_hash(root):
    """Exact palette/packed-state comparison implies equality of every stored voxel."""
    digest = hashlib.sha256()
    for section in root['sections']:
        digest.update(int(section['Y']).to_bytes(2, 'big', signed=True))
        if 'block_states' in section:
            stream = io.BytesIO()
            section['block_states'].write(stream)
            digest.update(stream.getvalue())
    return digest.hexdigest()


def build_navigation(pack, mapping, dimension, ground_y=65):
    functions = pack / f'data/{FUNCTION_NS}/functions'
    (functions / 'tp').mkdir(parents=True)
    groups = {}
    for part in mapping['parts']:
        groups.setdefault(part['structure_id'], []).append(part)
    titles = mapping.get('structure_titles', {})
    room_ids = mapping.get('registered_room_ids', {})

    def function(name, commands):
        (functions / (name + '.mcfunction')).write_text('\n'.join(commands) + '\n', encoding='utf-8')

    def tell(value):
        return 'tellraw @s ' + json.dumps(value, ensure_ascii=False, separators=(',', ':'))

    origin = mapping.get('spawn', [12, 64, 12])
    function('enter', [f'execute in {dimension} run tp @s {origin[0]} {origin[1] + 1} {origin[2]}',
                       f'function {FUNCTION_NS}:menu'])
    function('menu', [f'function {FUNCTION_NS}:page_01'])
    function('welcome', [tell({'text': '已进入注册建筑展示维度。点击下方目录传送。', 'color': 'gold'}),
                         tell([{'text': '[建筑目录]', 'color': 'aqua', 'clickEvent': {
                             'action': 'run_command', 'value': f'/function {FUNCTION_NS}:menu'}},
                               {'text': '  [旁观查看]', 'color': 'green', 'clickEvent': {
                                   'action': 'run_command', 'value': '/gamemode spectator'}},
                               {'text': '  [创造编辑]', 'color': 'yellow', 'clickEvent': {
                                   'action': 'run_command', 'value': '/gamemode creative'}}]),
                         'tag @s add saodg_gallery_dimension_seen'])
    # distance makes this player selector dimension-limited; no global welcome/gamerules.
    function('tick', [f'execute in {dimension} as @a[distance=0..,tag=!saodg_gallery_dimension_seen] '
                      f'run function {FUNCTION_NS}:welcome'])
    tick = pack / 'data/minecraft/tags/functions/tick.json'
    tick.parent.mkdir(parents=True)
    write_json(tick, {'values': [f'{FUNCTION_NS}:tick']})
    entries = list(groups.items())
    page_count = (len(entries) + 11) // 12
    for page in range(page_count):
        commands = [tell({'text': f'已注册建筑 {page + 1}/{page_count} · 点击名称传送', 'color': 'gold'})]
        for sid, parts in entries[page * 12:(page + 1) * 12]:
            low = [min(p['world_origin'][a] for p in parts) for a in range(3)]
            high = [max(p['world_origin'][a] + p['size'][a] for p in parts) for a in range(3)]
            x, y, z = (low[0] + high[0]) // 2, high[1] + 12, high[2] + 12
            function(f'tp/{sid}', [f'execute in {dimension} if entity @s[gamemode=creative] run tp @s {x} {y} {z} 180 30',
                                    f'execute in {dimension} if entity @s[gamemode=spectator] run tp @s {x} {y} {z} 180 30',
                                    f'execute in {dimension} unless entity @s[gamemode=creative] '
                                    f'unless entity @s[gamemode=spectator] run tp @s {low[0] - 4} {ground_y} {low[2] - 4} -45 0',
                                    tell({'text': titles.get(sid, sid), 'color': 'aqua'})])
            commands.append(tell({'text': f'{sid} {titles.get(sid, sid)[:48]}', 'color': 'aqua',
                                  'clickEvent': {'action': 'run_command', 'value': f'/function {FUNCTION_NS}:tp/{sid}'},
                                  'hoverEvent': {'action': 'show_text', 'contents': {
                                      'text': f'{dimension}\n{room_ids.get(sid, sid)}'}}}))
        buttons = []
        for label, number in [('上一页', page), ('下一页', page + 2)]:
            if 1 <= number <= page_count:
                buttons.append({'text': f'[{label}] ', 'color': 'green', 'clickEvent': {
                    'action': 'run_command', 'value': f'/function {FUNCTION_NS}:page_{number:02}'}})
        if buttons:
            commands.append(tell(buttons))
        function(f'page_{page + 1:02}', commands)


def build_bundle(world, output, dimension=DEFAULT_DIMENSION, progress=None):
    world, output = Path(world).resolve(), Path(output).resolve()
    if output == world or world in output.parents:
        raise ValueError('Bundle output must be outside the source world')
    target_relative = dimension_directory(Path('.'), dimension)
    if not str(target_relative).replace('\\', '/').startswith('dimensions/'):
        raise ValueError('Bundle must create a new custom dimension, not a vanilla dimension')
    level = nbt.load(world / 'level.dat')['Data']
    if int(level['DataVersion']) != DATA_VERSION:
        raise ValueError('Bundle requires Java 1.20.1')
    generator = level['WorldGenSettings']['dimensions']['minecraft:overworld']['generator']
    if str(generator['type']) != 'minecraft:flat':
        raise ValueError('Only flat authoring gallery worlds are supported')
    mapping = read_json(world / 'structure_map.json')
    validate_map(mapping)
    if mapping['dimension'] != 'minecraft:overworld':
        raise ValueError('Source gallery must use its overworld mapping')
    source_map_sha = sha256(world / 'structure_map.json')
    regions = sorted((world / 'region').glob('*.mca'))
    if not regions:
        raise ValueError('Source has no region files')
    source_hashes = {str(p): sha256(p) for p in regions + sorted((world / 'region').glob('*.mcc'))}
    with new_directory(output) as stage:
        overlay = stage / 'overlay'
        target = overlay / target_relative
        region_dir = target / 'region'
        region_dir.mkdir(parents=True)
        chunk_count = 0
        for path in regions:
            chunks = region_chunks(path)
            expected = {coords: block_states_hash(root) for coords, root in chunks.items()}
            for root in chunks.values():
                for section in root['sections']:
                    if 'biomes' in section:
                        section['biomes'] = nbt.Compound({'palette': nbt.List[nbt.String](['minecraft:the_void'])})
            destination = region_dir / path.name
            write_region(destination, chunks)
            actual = region_chunks(destination)
            if {coords: block_states_hash(root) for coords, root in actual.items()} != expected:
                raise ValueError(f'Block states changed in {path.name}')
            if any(str(s['biomes']['palette'][0]) != 'minecraft:the_void'
                   for root in actual.values() for s in root['sections'] if 'biomes' in s):
                raise ValueError('Biome readback mismatch')
            chunk_count += len(chunks)
            if progress:
                progress(f'Copied and verified {path.name}: {len(chunks)} chunks')
        mapping['dimension'] = dimension
        mapping['installation'] = 'server_save_overlay_without_level_dat'
        write_json(target / 'structure_map.json', mapping)
        for name in ['building_index.json', '建筑目录.html', '建筑坐标.csv', '展区地图.png']:
            if (world / name).exists():
                shutil.copy2(world / name, target / name)
        pack = overlay / 'datapacks' / PACK_NAME
        pack.mkdir(parents=True)
        write_json(pack / 'pack.mcmeta', {'pack': {'pack_format': 15, 'description': 'SAODG 已注册建筑独立展示维度（1.20.1）'}})
        namespace, location = dimension.split(':', 1)
        definition = pack / 'data' / namespace / 'dimension' / (location + '.json')
        definition.parent.mkdir(parents=True, exist_ok=True)
        write_json(definition, {'type': 'saodg_gallery:gallery', 'generator': {
            'type': 'minecraft:flat', 'settings': {'biome': 'minecraft:the_void', 'features': False,
            'lakes': False, 'structure_overrides': [], 'layers': [
                {'height': int(layer['height']), 'block': str(layer['block'])}
                for layer in generator['settings']['layers']]}}})
        type_file = pack / 'data/saodg_gallery/dimension_type/gallery.json'
        type_file.parent.mkdir(parents=True, exist_ok=True)
        # Fields/range verified against Mojang 1.20.1's overworld dimension_type.
        write_json(type_file, {'ambient_light': 0.3, 'bed_works': False, 'coordinate_scale': 1.0,
                              'effects': 'minecraft:overworld', 'fixed_time': 6000, 'has_ceiling': False,
                              'has_raids': False, 'has_skylight': True, 'height': 384, 'logical_height': 384,
                              'min_y': -64, 'infiniburn': '#minecraft:infiniburn_overworld',
                              'monster_spawn_block_light_limit': 0, 'monster_spawn_light_level': 0,
                              'natural': False, 'piglin_safe': False, 'respawn_anchor_works': False,
                              'ultrawarm': False})
        ground_y = -64 + sum(int(layer['height']) for layer in generator['settings']['layers']) + 1
        build_navigation(pack, mapping, dimension, ground_y=ground_y)
        dimension_path = str(target_relative).replace('\\', '/')
        instructions = f'''# 云端服务器增量导入（Minecraft Java 1.20.1）

1. 停服并备份目标存档。将 ZIP 内的 datapacks/ 与 dimensions/ 合并上传到服务器的存档根目录（server.properties 的 level-name 指向的目录）。
2. 完整重启服务器；新增维度不能只用 /reload。若数据包被禁用，启用 file/{PACK_NAME} 后再完整重启。
3. OP 玩家执行 /function {FUNCTION_NS}:enter 进入，执行 /function {FUNCTION_NS}:menu 打开目录。

维度 ID：{dimension}。坐标映射：{dimension_path}/structure_map.json。
不覆盖 level.dat、主世界 region、玩家数据或原副本维度；不修改服务器的全局 gamerule、玩家模式或默认出生点。
新维度固定白天，采用原版刷怪表为空的虚空生物群系；建筑方块和坐标不变。只有进入展示维度的玩家收到目录提示。
使用旁观/创造入口需要 OP 权限；创造/旁观模式传到空中观察点，其他模式传到建筑外侧地面，不自动改变模式。返回主世界请使用服务器已有回城命令或 OP 指定的安全传送点。
如果同名维度已经有编辑成果，更新 region 前先回导或备份；本包的对应 region 会替换旧文件。

编辑后停服并下载实际服务器存档，用本工程工具回导，例如：
python tools/structures/structure_world.py export --world <下载的存档目录> --dimension {dimension} --structure r011 --output <新的回导目录>

本包已做文件级区块/映射校验，未执行云端服务器启动、传送和多人验证。
'''
        (stage / '安装与回导说明.md').write_text(instructions, encoding='utf-8')
        (pack / '安装与回导说明.md').write_text(instructions, encoding='utf-8')
        if sha256(world / 'structure_map.json') != source_map_sha or any(sha256(Path(p)) != h for p, h in source_hashes.items()):
            raise ValueError('Source gallery changed during packaging; stop editing it and retry')
        archive = stage / 'SAODG_Registered_Gallery_Dimension.zip'
        with zipfile.ZipFile(archive, 'x', compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
            for path in sorted(overlay.rglob('*')):
                if path.is_file():
                    z.write(path, path.relative_to(overlay))
        with zipfile.ZipFile(archive) as z:
            if z.testzip() is not None or any(Path(p).name in {'level.dat', 'level.dat_old'} for p in z.namelist()):
                raise ValueError('Archive verification failed')
        report = {'passed': True, 'dimension': dimension, 'source_world': str(world),
                  'source_map_sha256': source_map_sha, 'structures': len({p['structure_id'] for p in mapping['parts']}),
                  'parts': len(mapping['parts']), 'chunks': chunk_count, 'regions': len(regions),
                  'all_chunk_block_state_containers_equal': True, 'biome': 'minecraft:the_void',
                  'dimension_vertical_range': [-64, 320], 'source_unchanged': True,
                  'contains_level_dat': False, 'changes_global_gamerules': False,
                  'archive_sha256': sha256(archive), 'archive_bytes': archive.stat().st_size,
                  'server_installed': False, 'game_loading_tested': False}
        write_json(stage / 'validation.json', report)
    return Path(output).resolve()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--world', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True, help='NEW bundle directory')
    parser.add_argument('--dimension', default=DEFAULT_DIMENSION)
    args = parser.parse_args()
    try:
        result = build_bundle(args.world, args.output, args.dimension, progress=lambda m: print(m, flush=True))
        print(json.dumps({'output': str(result)}, ensure_ascii=False))
    except (ValueError, KeyError, TypeError, OSError, EOFError) as error:
        parser.exit(2, f'error: {error}\n')


if __name__ == '__main__':
    main()
