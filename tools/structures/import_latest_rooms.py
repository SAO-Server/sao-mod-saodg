"""Import the existing 20-room draft batch without changing its authored geometry."""

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

from pathlib import Path
import collections
import gzip
import hashlib
import json
import math
import shutil
from tools.structures.nbt_read import read_nbt

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'build/nbt_models/sao_twenty_1x1_20261030'
DATA = ROOT / 'src/main/resources/data/saodg'
AIR = {'minecraft:air', 'minecraft:cave_air', 'minecraft:void_air'}


def main():
    manifest = []
    for directory in sorted(SOURCE.glob('[0-9][0-9]_*')):
        if not directory.is_dir():
            continue
        coordinates = json.loads((directory / 'coordinates.json').read_text(encoding='utf-8'))
        validation = json.loads((directory / 'validation.json').read_text(encoding='utf-8'))
        routes = json.loads((directory / 'routes_48.json').read_text(encoding='utf-8')) if (directory / 'routes_48.json').exists() else validation['collision_routes']
        assert routes['passed'] and coordinates['size'][0] == coordinates['size'][2] == 48
        if (directory / 'routes_49.json').exists():
            assert json.loads((directory / 'routes_49.json').read_text(encoding='utf-8'))['passed']
        else:
            assert coordinates['cells'] == [[0, 0]], 'Multi-cell rooms require explicit 49-grid verification'
        states = {}
        files = []
        for layer in ['body', 'walls']:
            source = directory / 'delivery' / ('p00_' + layer + '.nbt')
            assert source.stat().st_size <= 2 * 1024 * 1024
            tag = read_nbt(gzip.decompress(source.read_bytes()))
            assert tag['size'] == coordinates['size'] and not tag['entities'] and tag['DataVersion'] == 3465
            for block in tag['blocks']:
                at = tuple(block['pos']); state = tag['palette'][block['state']]
                assert 'nbt' not in block and at not in states and state['Name'] not in AIR
                assert state['Name'].startswith('minecraft:')
                states[at] = state
            files.append((source, DATA / 'structures/latest' / directory.name / source.name))
        runtime = read_nbt(gzip.decompress((directory / 'runtime/parts/p00.nbt').read_bytes()))
        assert len(runtime['blocks']) == math.prod(coordinates['size'])
        for block in runtime['blocks']:
            state = runtime['palette'][block['state']]
            assert state == states.get(tuple(block['pos']), {'Name': 'minecraft:air'})

        candidates = set()
        for target in routes['targets']:
            assert target['reachable']
            for x, y, z in target.get('path', []):
                if abs(x % 1 - .5) > .001 or abs(z % 1 - .5) > .001 or abs(y - round(y)) > .001:
                    continue
                at = (math.floor(x), round(y), math.floor(z))
                below = states.get((at[0], at[1] - 1, at[2]), {}).get('Name', 'minecraft:air')
                if not (2 <= at[0] <= 45 and 2 <= at[2] <= 45) or below in AIR:
                    continue
                if any(word in below for word in ['stairs', 'slab', 'wall', 'fence', 'trapdoor', 'carpet', 'bars', 'chain', 'water', 'glass_pane', 'lantern', 'leaves', 'flower']):
                    continue
                if all((at[0], at[1] + dy, at[2]) not in states for dy in range(3)):
                    candidates.add(at)
        assert len(candidates) >= 5, directory.name
        start = coordinates.get('start', coordinates.get('arrival'))
        arrival = min(candidates, key=lambda p: sum((p[i] + (.5 if i != 1 else 0) - start[i]) ** 2 for i in range(3)))
        available = [p for p in sorted(candidates) if sum((p[i] - arrival[i]) ** 2 for i in range(3)) >= 36]
        spawns = []
        for _ in range(4):
            assert available, directory.name
            chosen = max(available, key=lambda p: min(sum((p[i] - q[i]) ** 2 for i in range(3)) for q in [arrival] + spawns))
            spawns.append(chosen); available.remove(chosen)
        ports = []
        y = coordinates['door_y']
        for declared in coordinates['ports']:
            facing = declared['facing'] if isinstance(declared, dict) else declared
            low, high = {'north': ([21, y, 0], [26, y + 4, 0]), 'south': ([21, y, 47], [26, y + 4, 47]),
                         'west': ([0, y, 21], [0, y + 4, 26]), 'east': ([47, y, 21], [47, y + 4, 26])}[facing]
            ports.append({'id': facing, 'facing': facing, 'min': low, 'max': high})
        identity = 'saodg:latest/' + directory.name
        definition = {'schema_version': 5, 'type': 'combat', 'parts': [{'body_template': identity + '/p00_body', 'wall_template': identity + '/p00_walls', 'offset': [0, 0, 0]}],
                      'footprint': [1, 1], 'cells': [[0, 0]], 'size': coordinates['size'], 'rotations': [0], 'door_y': y,
                      'selection_priority': 100, 'ports': ports, 'spawns': spawns, 'arrival': arrival, 'secrets': [], 'secret_scenes': [],
                      'enemies': 4, 'health': 30, 'attack': 3, 'encounter': 'saodg:ruins/combat_light'}
        target = DATA / 'rooms/latest' / (directory.name + '.json')
        if target.exists():
            assert json.loads(target.read_text(encoding='utf-8')) == json.loads(json.dumps(definition)), 'Preserve changed adapter metadata'
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(json.dumps(definition, ensure_ascii=False, indent=4) + '\n', encoding='utf-8')
        for source, destination in files:
            destination.parent.mkdir(parents=True, exist_ok=True)
            if destination.exists():
                assert destination.read_bytes() == source.read_bytes(), 'Preserve changed production template'
            else:
                shutil.copy2(source, destination)
        manifest.append({'id': identity, 'source': directory.relative_to(ROOT).as_posix(), 'arrival': arrival, 'spawns': spawns,
                         'rotations': [0], 'stage': 'existing draft; no refinement performed',
                         'files': [{'source': source.relative_to(ROOT).as_posix(), 'destination': destination.relative_to(ROOT).as_posix(),
                                    'sha256': hashlib.sha256(source.read_bytes()).hexdigest()} for source, destination in files]})
    assert len(manifest) == 20
    dungeon = DATA / 'dungeons/ruins_01.json'; definition = json.loads(dungeon.read_text(encoding='utf-8'))
    definition['layout']['room_pool'].extend(row['id'] for row in manifest if row['id'] not in definition['layout']['room_pool'])
    definition['content_version'] = 'ruins-sao-latest-23'
    dungeon.write_text(json.dumps(definition, ensure_ascii=False, indent=4) + '\n', encoding='utf-8')
    report = ROOT / 'docs/validation/authoring/LATEST_ROOM_IMPORT_2026-10-30.json'
    report.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('Imported 20 existing 48-block 1x1 drafts, 40 original layer files; original refined multi-cell rooms retained.')


if __name__ == '__main__':
    main()
