"""Audit the user's selected buildings and import their original, unmodified NBT.

Run without --write for a source audit. --stage --write prepares the isolated
GameTest input; --write --runtime-report finalizes only passing definitions.
Only files owned by this importer (rooms/selected and structures/selected) change.
"""

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

from pathlib import Path
import argparse
import collections
import gzip
import hashlib
import itertools
import json
import math
import re
import shutil

from tools.structures.nbt_read import read_nbt

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'build/选择'
DATA = ROOT / 'src/main/resources/data/saodg'
REPORT = ROOT / 'docs/validation/authoring/SELECTED_ROOM_IMPORT_2026-10-30.json'
AIR = {'minecraft:air', 'minecraft:cave_air', 'minecraft:void_air'}
NAMES = {1: '十字铸造殿', 2: '十字墓庭', 3: '十字分拣厅', 4: '十字蓄水殿',
         5: '丁字装配殿', 49: '残破教堂转角走廊', 50: '残破教堂转角走廊',
         51: '残破教堂直廊', 52: '残破教堂三岔廊', 53: '神秘地下室', 54: '残破教堂',
         55: '废弃神社长殿', 56: '废弃神社长殿·精修', 71: '凯旋阶廊', 72: '银辉大教堂',
         99: '银肋扇形大厅', 100: '苔冠巡行庭', 101: '潮阶闸渠',
         122: '茶药共庭', 125: '闸机工坊', 126: '阶层档案馆', 128: '双生育种房', 129: '跨层潮汐工场'}
THEMES = {'forge': {1, 5, 60, 109, 115, 123, 125}, 'tomb': {2, 26},
          'archive': {3, 33, 69, 108, 112, 126}, 'waterworks': {4, 9, 27, 62, 101, 114, 118, 121, 124, 129},
          'garden': {25, 97, 100, 110, 119, 122, 128}, 'sacred': {49, 50, 51, 52, 53, 54, 55, 56, 61, 71, 72, 117},
          'guild': {7, 32, 57, 58, 59, 74, 82, 83, 84, 102, 103, 104, 107, 111, 113, 116},
          'crystal': {6, 99}, 'ruins': {80}}


def read(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=4) + '\n', encoding='utf-8')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def template_signature(definition):
    return tuple(sorted((tuple(part['offset']), tuple((key, sha(DATA / 'structures' / (part[key].split(':')[1] + '.nbt')))
                            for key in ['template', 'body_template', 'wall_template'] if key in part))
                        for part in definition.get('parts', [dict(template=definition.get('template'), offset=[0, 0, 0])])))


def reuse_existing(identity, definition, files, existing):
    # Exact bytes AND part offsets are required. Similar names are never aliases.
    source_hashes = {destination.relative_to(DATA / 'structures').with_suffix('').as_posix(): sha(source) for source, destination in files}
    signature = tuple(sorted((tuple(part['offset']), tuple((key, source_hashes[part[key].split(':')[1]])
                        for key in ['template', 'body_template', 'wall_template'] if key in part)) for part in definition['parts']))
    match = existing.get(signature)
    if match is None:
        return identity, definition, files
    target, prior = match
    identity = 'saodg:' + target.relative_to(DATA / 'rooms').with_suffix('').as_posix()
    # Keep existing gameplay markers and encounter settings; attach only identity.
    metadata = definition['identity']
    metadata['display_name'] = 'room.saodg.' + identity.split(':')[1].replace('/', '.')
    definition = dict(prior, identity=metadata)
    by_hash = {sha(source): source for source, destination in files}
    reused_files = []
    for part in prior.get('parts', []):
        for key in ['template', 'body_template', 'wall_template']:
            if key in part:
                destination = DATA / 'structures' / (part[key].split(':')[1] + '.nbt')
                reused_files.append((by_hash[sha(destination)], destination))
    return identity, definition, reused_files


def require(condition, message):
    if not condition:
        raise ValueError(message)


def state_map(path, sparse, expected_hashes):
    relative = path.relative_to(SOURCE).as_posix()
    require(relative in expected_hashes and sha(path) == expected_hashes[relative], '选择副本与复制校验不符: ' + relative)
    require(path.stat().st_size <= 2 * 1024 * 1024, '压缩NBT超过2MiB')
    nbt = read_nbt(gzip.decompress(path.read_bytes()))
    require(nbt.get('DataVersion') == 3465, '不是Minecraft 1.20.1 DataVersion 3465')
    size = nbt['size']
    require(len(size) == 3 and all(1 <= n <= 48 for n in size), '分片每轴必须在1到48之间')
    require(not nbt.get('entities') and 'palettes' not in nbt, '不允许实体或多变体模板')
    palette = nbt['palette']
    for state in palette:
        name = state['Name']
        require(name.startswith('minecraft:') and not any(v in name for v in ['command_block', 'structure_block', 'jigsaw', 'spawner', 'portal']), '不安全方块: ' + name)
    states, positions = {}, set()
    for block in nbt['blocks']:
        at = tuple(block['pos'])
        require('nbt' not in block and len(at) == 3 and at not in positions and all(0 <= n < bound for n, bound in zip(at, size)), '方块实体/重复/越界坐标')
        require(0 <= block['state'] < len(palette), '无效调色板索引')
        positions.add(at)
        state = palette[block['state']]
        require(not sparse or state['Name'] not in AIR, '稀疏层不能包含空气')
        if state['Name'] not in AIR:
            states[at] = state
    require(sparse or len(positions) == math.prod(size), '完整NBT必须包含整个体积的空气')
    return size, states


def shape_name(cells, width, depth):
    if len(cells) == 1:
        return 'single'
    if width == 1 or depth == 1:
        return 'line_' + str(len(cells))
    return {3: 'l', 4: 'square' if len(cells) == width * depth else 't', 5: 'cross'}[len(cells)]


def collect_positions(value):
    if isinstance(value, dict):
        for key, child in value.items():
            if key in {'size', 'offset', 'min', 'max', 'camera', 'look', 'probes'}:
                continue
            if key in {'path', 'feet', 'start', 'arrival', 'safe_arrival', 'arrival_feet', 'targets', 'feet_targets', 'required_targets', 'targets_player_feet', 'necessary_targets'}:
                yield from collect_positions(child)
            elif isinstance(child, (dict, list)):
                yield from collect_positions(child)
    elif isinstance(value, list):
        if len(value) == 3 and all(isinstance(v, (int, float)) for v in value):
            yield value
        else:
            for child in value:
                yield from collect_positions(child)


def candidate(item, hashes):
    directory = SOURCE / item['directory']
    coordinates = read(directory / 'coordinates.json')
    number = item['id']
    asset = 'corridor_corner' if number in {49, 50} else 'aincrad_labyrinth' if number == 80 else item['name']
    if number in {49, 50, 51, 52, 53, 54, 80, 82, 83, 84}:
        coordinates = coordinates[asset]
    supplied = {}
    if number == 27:
        supplied = read(directory / 'room.json')
    elif number == 123:
        supplied = read(directory / 'data/saodg/rooms/trial_a/countertide_bell_foundry.json')
    elif number == 124:
        supplied = read(directory / 'suspended_star_tidewell.room.json')
    size = coordinates.get('size', coordinates.get('author_size'))
    require(size and size[0] % 48 == size[2] % 48 == 0 and 8 <= size[1] <= 48,
            '占地/高度不符合48格单元规范，原尺寸=' + str(size))
    width, height, depth = size[0] // 48, size[1], size[2] // 48
    cells = sorted(coordinates.get('cells', list(itertools.product(range(width), range(depth)))))
    cells = [tuple(c) for c in cells]
    require(len(set(cells)) == len(cells) and all(0 <= x < width and 0 <= z < depth for x, z in cells), '占地非法')
    reached, queue = {cells[0]}, [cells[0]]
    for x, z in queue:
        for dx, dz in [(1, 0), (-1, 0), (0, 1), (0, -1)]:
            at = x + dx, z + dz
            if at in cells and at not in reached:
                reached.add(at); queue.append(at)
    require(len(reached) == len(cells), '占地不连通')
    door_y = coordinates['door_y']
    require(2 <= door_y < height - 5, '门高未预留地板/顶面')
    ports = []
    for index, raw in enumerate(supplied.get('ports', coordinates.get('ports', coordinates.get('external_ports', [])))):
        if isinstance(raw, str):
            low, high = {'north': ([21, door_y, 0], [26, door_y + 4, 0]), 'south': ([21, door_y, 47], [26, door_y + 4, 47]),
                         'west': ([0, door_y, 21], [0, door_y + 4, 26]), 'east': ([47, door_y, 21], [47, door_y + 4, 26])}[raw]
            ports.append(dict(id=raw, facing=raw, min=low, max=high))
        else:
            ports.append({k: raw[k] for k in ['facing', 'min', 'max']} | {'id': raw.get('id', raw['facing'] + '_' + str(index))})
    require(ports, '未声明标准外部门洞')
    theme = next(theme for theme, ids in THEMES.items() if number in ids)
    shape = shape_name(cells, width, depth)
    slug = re.sub('[^a-z0-9_/]+', '_', item['directory'].lower()).strip('_/')
    if number in {49, 50, 51, 52, 53, 54, 80, 82, 83, 84}:
        slug += '/' + asset
    identity = 'saodg:selected/' + shape + '/' + slug
    parts, states, files = [], {}, []
    for x, z in cells:
        stem = f'p{x}{z}'
        pair = directory / 'delivery' / (stem + '_body.nbt'), directory / 'delivery' / (stem + '_walls.nbt')
        if number == 27:
            pair = directory / (stem + '_interior.nbt'), directory / (stem + '_walls.nbt')
        full = next((p for p in [directory / 'runtime/parts' / (stem + '.nbt'), directory / 'parts' / (stem + '.nbt'), directory / (stem + '.nbt')] if p.exists()), None)
        if len(cells) == 1 and full is None:
            full = next(iter(directory.glob('*.nbt')), None)
            if number in {80, 82, 83, 84}:
                full = directory / (asset + '.nbt')
            if number == 123:
                full = directory / 'data/saodg/structures/trial_a/countertide_bell_foundry.nbt'
            if number == 124:
                full = directory / 'suspended_star_tidewell.nbt'
        part = {'offset': [48 * x, 0, 48 * z]}
        local = {}
        if all(p.exists() for p in pair):
            for key, path in zip(['body_template', 'wall_template'], pair):
                dims, layer = state_map(path, True, hashes)
                require(dims == [48, height, 48] and not local.keys() & layer.keys(), '主体/墙层尺寸不符或重叠')
                local.update(layer)
                part[key] = identity + '/' + path.stem
                files.append((path, DATA / 'structures' / (identity.split(':')[1] + '/' + path.name)))
            if full:
                dims, complete = state_map(full, False, hashes)
                require(dims == [48, height, 48] and complete == local, '主体/墙层合成与完整原件不一致')
        else:
            require(full is not None, '缺少可用的完整分片或主体/墙层')
            dims, local = state_map(full, False, hashes)
            require(dims == [48, height, 48], '完整分片尺寸不符')
            part['template'] = identity + '/' + stem
            files.append((full, DATA / 'structures' / (identity.split(':')[1] + '/' + stem + '.nbt')))
        parts.append(part)
        states.update({(px + x * 48, y, pz + z * 48): state for (px, y, pz), state in local.items()})
    for port in ports:
        low, high = port['min'], port['max']; facing = port['facing']
        require(low[1] == door_y and high[1] == door_y + 4, '门口高度不符')
        axis, tangent = (0, 2) if facing in {'east', 'west'} else (2, 0)
        require(low[axis] == high[axis] and high[tangent] - low[tangent] == 5 and low[tangent] % 48 == 21, '门口必须居中6格宽')
        cell = low[0] // 48, low[2] // 48
        dx, dz = {'north': (0, -1), 'south': (0, 1), 'west': (-1, 0), 'east': (1, 0)}[facing]
        require(cell in cells and (cell[0] + dx, cell[1] + dz) not in cells and low[axis] % 48 == (47 if facing in {'east', 'south'} else 0), '门口不是占用单元外边界')
        for at in itertools.product(*(range(a, b + 1) for a, b in zip(low, high))):
            require(at not in states, '声明门洞被建筑阻塞: ' + str(at))

    def safe(at):
        x, y, z = at
        floor = states.get((x, y - 1, z), {})
        name = floor.get('Name', '')
        # Conservative marker candidates only. The Forge fixture checks actual shapes.
        return (name and not any(word in name for word in ['stairs', 'slab', 'wall', 'fence', 'trapdoor', 'carpet', 'bars', 'chain', 'water', 'lava', 'pane', 'lantern', 'leaves', 'flower', 'campfire', 'magma', 'cactus', 'fire'])
                and 1 <= x % 48 <= 46 and 1 <= z % 48 <= 46 and 1 <= y < height - 3
                and all((x, y + dy, z) not in states for dy in range(3)))

    hints = list(collect_positions(coordinates)) + supplied.get('spawns', [])
    for file in sorted(directory.glob('*.json')):
        if any(word in file.stem for word in ['route', 'validation', 'verification']):
            hints.extend(collect_positions(read(file)))
    candidates = {tuple(math.floor(v) for v in at) for at in hints if len(at) == 3}
    candidates = {at for at in candidates if safe(at)}
    if len(candidates) < 8:
        candidates.update((x, door_y, z) for x, y, z in states if y == door_y - 1 and safe((x, door_y, z)))
    require(len(candidates) >= 5, '不足5个保守安全落点候选')
    first = ports[0]; reference = [(a + b) / 2 for a, b in zip(first['min'], first['max'])]; reference[1] = door_y
    for key in ['arrival', 'start', 'safe_arrival', 'arrival_feet', 'safe_start']:
        if isinstance(coordinates.get(key), list):
            reference = coordinates[key]; break
    if 'arrival' in supplied:
        reference = supplied['arrival']
    arrival = min(sorted(candidates), key=lambda at: sum((a - b) ** 2 for a, b in zip(at, reference)))
    available = [p for p in sorted(candidates) if sum((a - b) ** 2 for a, b in zip(p, arrival)) >= 36]
    spawns = []
    for _ in range(4):
        require(available, '缺少分散刷怪点')
        chosen = max(available, key=lambda at: min(sum((a - b) ** 2 for a, b in zip(at, q)) for q in [arrival] + spawns))
        available.remove(chosen); spawns.append(chosen)
    if supplied.get('spawns') and all(safe(tuple(at)) for at in supplied['spawns']):
        spawns = supplied['spawns']
    name = NAMES.get(number, coordinates.get('name_zh', coordinates.get('name', coordinates.get('title', item['name']))))
    # Building themes do not invent puzzle controllers, blood gates or bosses.
    kind = 'safe' if number in {83, 84} else 'combat'
    connections = 'dead_end' if len(ports) == 1 else 'straight' if len(ports) == 2 and {p['facing'] for p in ports} in [{'north', 'south'}, {'east', 'west'}] else 'corner' if len(ports) == 2 else 'junction'
    definition = dict(schema_version=5, type=kind, parts=parts, footprint=[width, depth], cells=cells, size=size,
                      rotations=[0], door_y=door_y, selection_priority=100, ports=ports, arrival=arrival,
                      spawns=spawns if kind == 'combat' else [], secrets=[], secret_scenes=[], enemies=4 if kind == 'combat' else 0,
                      health=30, attack=3,
                      identity=dict(display_name='room.saodg.' + identity.split(':')[1].replace('/', '.'),
                                    catalog_ids=[number], source=item['directory'], shape=shape, theme=theme, connections=connections))
    if kind == 'combat':
        definition['encounter'] = 'saodg:ruins/combat_light'
    return identity, definition, files, name


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--write', action='store_true')
    parser.add_argument('--stage', action='store_true', help='Explicitly stage unverified definitions for isolated GameTest; finalize before packaging')
    parser.add_argument('--runtime-report', type=Path)
    parser.add_argument('--report', type=Path, help='Override the audit output; dry runs default to logs, imports to docs/validation')
    args = parser.parse_args()
    if args.write and not args.stage and not args.runtime_report:
        parser.error('写入前需要 --stage 明确暂存供测试，或 --runtime-report 提供运行时检查结果')
    selection = read(SOURCE / '选择清单.json')
    hashes = {entry['path']: entry['sha256'] for entry in read(SOURCE / '复制校验.json')['files']}
    runtime = read(args.runtime_report) if args.runtime_report else None
    runtime_rooms = {row['id']: row for row in runtime['rooms']} if runtime else {}
    # Finalization consumes the staged source audit, whose files are rehashed.
    # A normal source audit always decodes and composes every original template.
    staged = read(REPORT) if runtime and REPORT.exists() else {}
    staged_rooms = {number: row for row in staged.get('rooms', []) for number in row['catalog_ids']}
    use_staged = staged.get('status') in {'source_audit_only', 'staged_for_runtime'}
    existing = {}
    for group in ['latest', 'refined']:
        for path in sorted((DATA / 'rooms' / group).glob('*.json')):
            definition = read(path)
            existing[template_signature(definition)] = path, definition
    records, imports = [], {}
    for item in selection['items']:
        row = dict(catalog_ids=[item['id']], name=NAMES.get(item['id'], item['name']), source=item['directory'])
        if item['id'] == 129:
            row['source_warning'] = '原交付报告标注旧49格拼接不兼容；原件未修改，本次以当前StructurePlacer重新复核。'
        if item['id'] == 50:
            alias = next(row for row in records if 49 in row['catalog_ids'])
            alias['catalog_ids'].append(50)
            if alias.get('id') in imports:
                imports[alias['id']][0]['identity']['catalog_ids'].append(50)
            continue
        try:
            saved = staged_rooms.get(item['id'], {}) if use_staged else {}
            if saved.get('status') == 'candidate':
                identity = saved['id']; definition = read(DATA / 'rooms' / (identity.split(':')[1] + '.json')); name = saved['name']
                files = [(ROOT / entry['source'], ROOT / entry['destination']) for entry in saved['files']]
                for source, destination in files:
                    expected = hashes[source.relative_to(SOURCE).as_posix()]
                    require(sha(source) == sha(destination) == expected, '暂存源文件/模组文件SHA256与已审计副本不符')
            else:
                identity, definition, files, name = candidate(item, hashes)
                identity, definition, files = reuse_existing(identity, definition, files, existing)
            row.update(id=identity, name=name, classification=definition['identity'], size=definition['size'],
                       type=definition['type'], arrival=definition['arrival'], spawns=definition['spawns'],
                       files=[dict(source=p.relative_to(ROOT).as_posix(), destination=q.relative_to(ROOT).as_posix(), sha256=sha(p)) for p, q in files])
            row['status'] = 'candidate'
            if runtime:
                result = runtime_rooms.get(identity)
                require(result is not None, '当前运行时报告缺少此房间')
                # Bind acceptance to the complete definition, including marker choices.
                require(result['definition_sha256'] == hashlib.sha256(json.dumps(definition, ensure_ascii=False, separators=(',', ':'), sort_keys=True).encode()).hexdigest(), '运行时报告与当前定义不匹配')
                row['runtime'] = result
                require(result['passed'], '; '.join(result['errors']))
                row['status'] = 'registered'
            imports[identity] = definition, files, name
        except (ValueError, KeyError, AssertionError) as error:
            row.update(status='rejected', reason=str(error))
        records.append(row)
        print(f"{item['id']:03} {row['status']}: {row['name']}" + (': ' + row['reason'] if 'reason' in row else ''), flush=True)
    if args.write:
        require(imports, '没有通过检查的房间；不修改模组资源')
        # Reject stale/unowned destinations rather than silently replacing them.
        owned = DATA / 'rooms/selected'
        destinations = set()
        template_destinations = set()
        languages = read(ROOT / 'src/main/resources/assets/saodg/lang/zh_cn.json')
        languages = {key: value for key, value in languages.items() if not key.startswith('room.saodg.selected.')}
        for identity, (definition, files, name) in imports.items():
            target = DATA / 'rooms' / (identity.split(':')[1] + '.json')
            write(target, definition); destinations.add(target)
            languages[definition['identity']['display_name']] = name
            for source, destination in files:
                template_destinations.add(destination)
                if destination.exists():
                    require(destination.read_bytes() == source.read_bytes(), '目标NBT已被修改: ' + str(destination))
                else:
                    destination.parent.mkdir(parents=True, exist_ok=True); shutil.copy2(source, destination)
        for stale in owned.rglob('*.json') if owned.exists() else []:
            if stale not in destinations:
                stale.unlink()
        template_root = DATA / 'structures/selected'
        for stale in template_root.rglob('*.nbt') if template_root.exists() else []:
            if stale not in template_destinations:
                require(stale.resolve().is_relative_to(template_root.resolve()) and sha(stale) in hashes.values(), '保留未知或已修改的旧导入文件: ' + str(stale))
                stale.unlink()
        write(ROOT / 'src/main/resources/assets/saodg/lang/zh_cn.json', languages)
        dungeon_path = DATA / 'dungeons/ruins_01.json'
        dungeon = read(dungeon_path)
        pool = [v for v in dungeon['layout']['room_pool'] if not v.startswith('saodg:selected/')]
        dungeon['layout']['room_pool'] = pool + sorted(v for v in imports if v not in pool)
        dungeon['content_version'] = 'ruins-selected-20261030'
        write(dungeon_path, dungeon)
    report = dict(source='build/选择', selected_entries=len(selection['items']), unique_buildings=len(records),
                  status='runtime_checked' if runtime else 'staged_for_runtime' if args.write else 'source_audit_only',
                  counts=dict(collections.Counter(row['status'] for row in records)), rooms=records,
                  limitations=['仅注册原朝向0度；未执行多人真人通行验收。', '建筑主题不自动生成谜题、秘密、血房或首领机制。'])
    write(args.report or (REPORT if args.write else ROOT / 'logs/selected-room-source-audit.json'), report)
    if args.write:
        accepted = [row for row in records if row['status'] != 'rejected']
        reused = sum(not row['id'].startswith('saodg:selected/') for row in accepted)
        lines = ['# 已选房间检查与注册（2026-10-30）', '',
                 f"来源为 `build/选择/选择清单.json` 的63个图册条目；49/50合并后为62座独立建筑。本次通过{len(accepted)}座，其中{reused}座复用已有ID，新增{len(accepted) - reused}座。", '',
                 '原NBT按字节保留；主体/墙层分片合成与完整原件逐块核对。原编号、中文名称、来源、占地形状、建筑主题和出口类别保存在房间 `identity` 中。', '',
                 '只声明原朝向0度。玩法类型以现有规则配置，建筑名称不会自动产生谜题、秘密、血房或首领机制。原有功能房和历史资源保留。', '',
                 '## 查询与识别', '', '需要管理员权限2。目录条目可以点击填入详情命令。', '',
                 '```mcfunction', '/saodg admin rooms selected', '/saodg admin rooms cross', '/saodg admin rooms waterworks', '/saodg admin rooms dead_end', '/saodg admin rooms 001',
                 '/saodg admin roominfo <房间ID>', '/saodg admin validate', '```', '',
                 '形状：`single`、`line_2`、`line_3`、`square`、`l`、`t`、`cross`；主题：`forge`、`tomb`、`archive`、`waterworks`、`garden`、`sacred`、`guild`、`crystal`、`ruins`。', '',
                 '## 注册目录', '', '| 图册编号 | 名称 | 玩法 / 形状 / 主题 / 出口 | 房间ID |', '| --- | --- | --- | --- |']
        for row in accepted:
            identity = row['classification']
            lines.append('| ' + ', '.join(f'{number:03}' for number in row['catalog_ids']) + ' | ' + row['name'] + ' | '
                         + ' / '.join([row['type'], identity['shape'], identity['theme'], identity['connections']]) + ' | `' + row['id'] + '` |')
        lines += ['', '## 未通过的建筑', '', '| 图册编号 | 名称 | 原因 |', '| --- | --- | --- |']
        for row in records:
            if row['status'] == 'rejected':
                lines.append('| ' + ', '.join(f'{number:03}' for number in row['catalog_ids']) + ' | ' + row['name'] + ' | ' + row['reason'].replace('|', '/') + ' |')
        lines += ['', '## 检查边界', '',
                  '运行时门槛使用 Forge 1.20.1 的真实注册表和碰撞形状检查当前 StructurePlacer 的49格最终写入计划，包括主体/墙层、拼缝、凹角和关闭的外门。空气洪水检查封闭性；0.6×1.8玩家体积在半格图上检查到达点、所有外门和所有刷怪点，不使用跳跃、飞行或穿墙。', '',
                  '这是静态放置计划和碰撞复核，未逐间在实体世界放置并真人走访；不涵盖液体动态、怪物寻路、双客户端、重连或重启验收。', '',
                  '129号 `whole_cut_trial` 的原交付报告仍保留“不兼容49格”的旧结论。本次原NBT未变，以当前铺缝/凹角处理后的放置计划重新复核，通过本次封闭性和声明目标通路检查；不将旧报告改写为已通过。', '',
                  '[逐文件来源、SHA256、分类和运行时结果](SELECTED_ROOM_IMPORT_2026-10-30.json)。', '']
        REPORT.with_suffix('.md').write_text('\n'.join(lines), encoding='utf-8')
    print(json.dumps(report['counts'], ensure_ascii=False))


if __name__ == '__main__':
    main()
