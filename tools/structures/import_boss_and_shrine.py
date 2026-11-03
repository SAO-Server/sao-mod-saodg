"""Integrate the other chats' completed, refined boss arenas and torii shrine.

Boss NBT is copied byte-for-byte. The expressly requested shrine door adaptation
is made on a separate complete master, then revalidated and split into layers.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import shutil
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / '.agents/skills/minecraft-nbt-modeler/scripts'))
from nbt_refine import read_master, save_master
from nbt_model import Model, AIR, ports, load
from nbt_collision import check_routes
from nbt_delivery import export_delivery, verify_delivery

DATA = ROOT / 'src/main/resources/data/saodg'
BOSSES = ROOT / 'build/nbt_models/boss_three_2x2_20261030/refinement_approved_20261030'
SHRINE = ROOT / 'build/nbt_models/torii_shrine_1x1_refinement_20261030'
OUT = ROOT / 'build/nbt_models/boss_and_fixed_shrine_integration_20261030'
SAFE_ID = 'saodg:fixed/torii_shrine'
RUNE = ROOT / 'build/nbt_models/rune_boss_antechamber_1x1_20261030'
BLOOD_ID = 'saodg:fixed/rune_blood_hall'


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=4) + '\n', encoding='utf-8')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def identity(room_id, source, shape, theme, connections):
    return dict(display_name='room.saodg.' + room_id.split(':')[1].replace('/', '.'),
                catalog_ids=[], source=source.relative_to(ROOT / 'build/nbt_models').as_posix(),
                shape=shape, theme=theme, connections=connections)


def parts(room_id, delivery):
    report = verify_delivery(delivery)
    return [dict(body_template=room_id + f"/p{part['cell'][0]}{part['cell'][1]}_body",
                 wall_template=room_id + f"/p{part['cell'][0]}{part['cell'][1]}_walls", offset=part['offset']) for part in report['parts']]


def adapt_shrine():
    source = SHRINE / 'refined_02/refined.master.json.gz'
    before, walls = read_master(source)
    source_hash = sha(source)
    model = Model(before.size); model.blocks = dict(before.blocks)
    declared = ports(['south', 'west', 'east'], 2)
    # The existing southern portal is capped during the enclosing-space check.
    for x in range(21, 27):
        for y in range(2, 7):
            model.put((x, y, 47), 'minecraft:stone_bricks'); walls.add((x, y, 47))
    for outer, inner in [(0, 1), (47, 46)]:
        # Clear the actual inner wall thickness, not just its outside face.
        for y in range(2, 7):
            for z in range(21, 27):
                model.put((inner, y, z), AIR); walls.discard((inner, y, z))
        for x in [outer, inner]:
            for z in range(20, 28):
                at = (x, 7, z); model.put(at, 'minecraft:dark_oak_log[axis=z]'); walls.add(at)
            for z in [20, 27]:
                for y in range(2, 7):
                    at = (x, y, z); model.put(at, 'minecraft:stripped_dark_oak_log[axis=y]'); walls.add(at)
    config = read(SHRINE / 'approved_draft_review/config.json')
    seal = model.check_sealed(config['interior_probes'])
    opened = model.open_ports(declared, 2)
    walls.intersection_update(model.blocks)
    targets = dict(config['targets'], west_port=[.5, 2, 23.5], east_port=[47.5, 2, 23.5])
    route = check_routes(model, config['start'], targets)
    if not route['passed']:
        raise ValueError('Shrine route check failed: ' + str([v for v in route['targets'] if not v['reachable']]))
    destination = OUT / 'torii_shrine'
    destination.mkdir(parents=True, exist_ok=True)
    save_master(destination / 'master_geometry.json.gz', model, walls)
    disk = model.save(destination / 'runtime/p00.nbt')
    assert load(destination / 'runtime/p00.nbt').blocks == model.blocks
    export_delivery(model, [[0, 0]], walls, destination / 'delivery',
                    'Original complete refined shrine wall mask, with explicitly requested side door openings and their jambs/lintels')
    changes = [(p, before.get(p), model.get(p)) for p in sorted(before.blocks.keys() | model.blocks.keys()) if before.get(p) != model.get(p)]
    assert all((p[0] in {0, 1, 46, 47} and 20 <= p[2] <= 27 and 2 <= p[1] <= 7) for p, old, new in changes)
    assert sha(source) == source_hash
    write(destination / 'coordinates.json', dict(size=list(model.size), cells=[[0, 0]], door_y=2, ports=declared,
                                                  arrival=[23, 2, 44], declared_rotations=[0, 90, 180, 270]))
    write(destination / 'validation.json', dict(source=str(source.relative_to(ROOT)), source_sha256=source_hash,
          source_unchanged=True, changed_blocks=len(changes), changes=changes, sealed_before_opening=seal,
          ports=opened, routes=route, disk=disk, runtime_rotations='requires Forge acceptance'))
    definition = dict(schema_version=5, type='safe', parts=parts(SAFE_ID, destination / 'delivery'), footprint=[1, 1],
                      cells=[[0, 0]], size=list(model.size), door_y=2, rotations=[0, 90, 180, 270], selection_priority=100,
                      ports=declared, spawns=[], arrival=[23, 2, 44], secrets=[], secret_scenes=[], enemies=0, health=30, attack=0,
                      identity=identity(SAFE_ID, destination, 'single', 'sacred', 'junction'))
    return SAFE_ID, '鸟居神社', definition, destination / 'delivery'


def main():
    parser = argparse.ArgumentParser(description=__doc__); parser.add_argument('--write', action='store_true'); args = parser.parse_args()
    summary = read(BOSSES / 'summary_refined.json')
    assert summary['status'] == 'all three approved models refined, validated and visually reviewed'
    rows = [adapt_shrine()]
    for item in summary['models']:
        source = Path(item['final_delivery']); assert source.resolve().is_relative_to(BOSSES.resolve())
        report = verify_delivery(source); master, walls = read_master(source.parent / 'refined.master.json.gz')
        assert master.fingerprint() == item['final_geometry_sha256'] == report['source_geometry_sha256']
        recovered = {}
        for x, z in [(0, 0), (0, 1), (1, 0), (1, 1)]:
            complete = load(source.parent / 'runtime' / f'p{x}{z}.nbt')
            recovered.update({(px + 48 * x, y, pz + 48 * z): value for (px, y, pz), value in complete.blocks.items()})
        assert recovered == master.blocks
        room_id = 'saodg:boss/' + item['id']
        definition = dict(schema_version=5, type='boss', entry_mode='portal', parts=parts(room_id, source), footprint=[2, 2],
                          cells=[[0, 0], [1, 0], [0, 1], [1, 1]], size=list(master.size), door_y=4, rotations=[0],
                          selection_priority=100, ports=[], arrival=[48, 4, 64],
                          spawns=[[48, 4, 48], [36, 4, 48], [60, 4, 48], [48, 4, 36], [48, 4, 60]],
                          secrets=[], secret_scenes=[], enemies=1, health=320, attack=6,
                          boss_seals=[[40, 4, 40], [56, 4, 40]], boss='saodg:ruin_sentinel',
                          identity=identity(room_id, source.parent, 'square', 'sacred' if item['id'] != '02_ember_foundry' else 'forge', 'portal'))
        for x, y, z in [definition['arrival'], *definition['spawns'], *definition['boss_seals']]:
            assert all(master.get((x, y + dy, z)) == AIR for dy in range(3)) and master.get((x, y - 1, z)) != AIR
        rows.append((room_id, item['name'], definition, source))
    # This chat's completed delivery is a reviewed initial model, copied unchanged.
    rune = load(RUNE / 'runtime/parts/p00.nbt'); rune_coordinates = read(RUNE / 'coordinates.json')
    rune_delivery = verify_delivery(RUNE / 'delivery')
    assert rune.fingerprint() == rune_delivery['source_geometry_sha256'] == read(RUNE / 'master_geometry.json')['geometry_sha256']
    aperture = rune_coordinates['portal_aperture']; plane = rune_coordinates['portal_plane_z']
    portal_cells = [[x, y, plane] for x in range(aperture['x'][0], aperture['x'][1] + 1)
                    for y in range(aperture['y_min'], aperture['y_max'] + 1)
                    if y <= math.floor(23 - max(0, abs(x - 23.5) - .5) * 1.15)]
    assert portal_cells and all(rune.get(tuple(at)) == AIR for at in portal_cells)
    blood = dict(schema_version=5, type='outpost', parts=parts(BLOOD_ID, RUNE / 'delivery'), footprint=[1, 1], cells=[[0, 0]],
                 size=list(rune.size), door_y=2, rotations=[0, 90, 180, 270], selection_priority=100,
                 ports=rune_coordinates['entrance'], arrival=rune_coordinates['arrival'],
                 spawns=[[16, 4, 14], [31, 4, 14], [16, 4, 26], [31, 4, 26]], secrets=[], secret_scenes=[],
                 enemies=4, health=45, attack=4, encounter='saodg:ruins/outpost',
                 boss_portal=dict(facing='south', cells=portal_cells),
                 identity=identity(BLOOD_ID, RUNE, 'single', 'runes', 'dead_end'))
    for x, y, z in [blood['arrival'], *blood['spawns']]:
        assert all(rune.get((x, y + dy, z)) == AIR for dy in range(3)) and rune.get((x, y - 1, z)) != AIR
    rows.append((BLOOD_ID, rune_coordinates['name'], blood, RUNE / 'delivery'))
    manifest = []
    for room_id, name, definition, source in rows:
        files = []
        for path in sorted(source.glob('*.nbt')):
            target = DATA / 'structures' / room_id.split(':')[1] / path.name
            files.append(dict(source=path.relative_to(ROOT).as_posix(), target=target.relative_to(ROOT).as_posix(), sha256=sha(path)))
            if args.write:
                target.parent.mkdir(parents=True, exist_ok=True)
                if target.exists() and target.read_bytes() != path.read_bytes():
                    raise ValueError('Refusing to replace a modified production template: ' + str(target))
                shutil.copy2(path, target)
        if args.write:
            write(DATA / 'rooms' / (room_id.split(':')[1] + '.json'), definition)
        manifest.append(dict(id=room_id, name=name, files=files, definition=definition))
    if args.write:
        path = DATA / 'dungeons/ruins_01.json'; dungeon = read(path); pool = []
        for room_id in dungeon['layout']['room_pool']:
            room = read(DATA / 'rooms' / (room_id.split(':')[1] + '.json'))
            if room['type'] not in {'safe', 'boss', 'outpost'}:
                pool.append(room_id)
        dungeon['layout']['room_pool'] = pool + [row[0] for row in rows]
        dungeon['content_version'] = 'ruins-boss-2x2-shrine-rune-blood-20261030'; write(path, dungeon)
        path = ROOT / 'src/main/resources/assets/saodg/lang/zh_cn.json'; language = read(path)
        for room_id, name, definition, source in rows:
            language[definition['identity']['display_name']] = name
        language['saodg.room.connections.portal'] = '传送入场'; language['saodg.room.theme.runes'] = '符文封印'; write(path, language)
    write(ROOT / 'docs/validation/authoring/BOSS_AND_FIXED_SHRINE_IMPORT_2026-10-30.json',
          dict(boss_chat='01a18ca8-3fbf-7441-bb62-deb639797692', shrine_chat='01a18c9f-6889-73c3-abe0-b308058e47ee',
               final_source_threads_completed=True, shrine_door_authorization='给鸟居房开门洞',
               rune_chat='01a18ccf-11e1-70a1-a40f-66d1cda8c9ee', rune_source_stage='completed initial model; no refinement or NBT modification performed',
               active_safe_room=SAFE_ID, active_blood_room=BLOOD_ID, boss_model_policy='all three final refined arenas, no physical doors, portal entry only',
               status='copied_requires_runtime_acceptance' if args.write else 'source_checked', rooms=manifest))
    print('Validated 3 completed boss sources, shrine side doors and rune blood room; ' + ('copied 28 layer NBTs and registered 5 rooms' if args.write else 'no production files written'))


if __name__ == '__main__':
    main()
