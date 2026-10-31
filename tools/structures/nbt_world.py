"""Java 1.20.1 structure and Anvil codecs; no dependency on the local skill."""
from __future__ import annotations

import gzip
import io
import math
from collections import OrderedDict
from pathlib import Path
import re
import struct
import time
import zlib

import nbtlib as nbt

DATA_VERSION = 3465
AIR = ('minecraft:air', ())
AIR_NAMES = {'minecraft:air', 'minecraft:cave_air', 'minecraft:void_air'}
RESOURCE = re.compile(r'[a-z0-9_.-]+:[a-z0-9_./-]+\Z')


def dimension_directory(world, dimension='minecraft:overworld'):
    """Resolve Java save dimension storage without permitting path traversal."""
    if not isinstance(dimension, str) or not RESOURCE.fullmatch(dimension):
        raise ValueError(f'Invalid dimension ID: {dimension!r}')
    namespace, location = dimension.split(':', 1)
    if namespace in {'.', '..'} or any(p in {'', '.', '..'} for p in location.split('/')):
        raise ValueError(f'Unsafe dimension ID: {dimension!r}')
    world = Path(world)
    vanilla = {'minecraft:overworld': world, 'minecraft:the_nether': world / 'DIM-1',
               'minecraft:the_end': world / 'DIM1'}
    return vanilla.get(dimension, world / 'dimensions' / namespace / location)


def xyz(value, label='coordinate'):
    if not isinstance(value, (list, tuple)) or len(value) != 3 or any(type(v) is not int for v in value):
        raise ValueError(f'{label} must contain three integers (X/Y/Z)')
    return tuple(value)


def state_key(value):
    name = str(value['Name'])
    props = value.get('Properties', {})
    if not RESOURCE.fullmatch(name) or any(not isinstance(v, str) for v in props.values()):
        raise ValueError(f'Invalid block state: {value}')
    return name, tuple(sorted((str(k), str(v)) for k, v in props.items()))


def state_tag(value):
    result = nbt.Compound({'Name': nbt.String(value[0])})
    if value[1]:
        result['Properties'] = nbt.Compound({k: nbt.String(v) for k, v in value[1]})
    return result


def positions(size):
    for y in range(size[1]):
        for z in range(size[2]):
            for x in range(size[0]):
                yield x, y, z


def read_structure_tags(path):
    """Decode structure tags without allocating an nbtlib scalar object per voxel.

    Large galleries read millions of block entries repeatedly; chunk/level IO
    still uses nbtlib. Counts are bounded to the supported structure workload.
    """
    data = Path(path).read_bytes()
    source = io.BytesIO(gzip.decompress(data) if data[:2] == b'\x1f\x8b' else data)

    def take(count):
        value = source.read(count)
        if len(value) != count:
            raise ValueError(f'{path}: truncated NBT')
        return value

    def number(code):
        return struct.unpack('>' + code, take(struct.calcsize(code)))[0]

    def string():
        return take(number('H')).decode('utf-8')

    def count():
        value = number('i')
        if not 0 <= value <= 1_000_000:
            raise ValueError(f'{path}: invalid NBT collection length')
        return value

    def tag(kind, depth=0):
        if depth > 64:
            raise ValueError(f'{path}: excessive NBT nesting')
        if kind in {1, 2, 3, 4, 5, 6}:
            return number({1: 'b', 2: 'h', 3: 'i', 4: 'q', 5: 'f', 6: 'd'}[kind])
        if kind == 7:
            return take(count())
        if kind == 8:
            return string()
        if kind == 9:
            child = number('B')
            return [tag(child, depth + 1) for _ in range(count())]
        if kind == 10:
            values = {}
            while True:
                child = number('B')
                if child == 0:
                    return values
                name = string()
                if name in values:
                    raise ValueError(f'{path}: duplicate NBT field {name}')
                values[name] = tag(child, depth + 1)
        if kind in {11, 12}:
            return [number('i' if kind == 11 else 'q') for _ in range(count())]
        raise ValueError(f'{path}: invalid NBT tag {kind}')

    if number('B') != 10:
        raise ValueError(f'{path}: NBT root is not a compound')
    string()
    root = tag(10)
    if source.read(1):
        raise ValueError(f'{path}: trailing bytes after NBT root')
    return root


def read_structure(path):
    root = read_structure_tags(path)
    if int(root.get('DataVersion', -1)) != DATA_VERSION:
        raise ValueError(f'{path}: requires Java 1.20.1 DataVersion={DATA_VERSION}')
    size = xyz([int(v) for v in root['size']], 'size')
    if any(not 1 <= v <= 48 for v in size):
        raise ValueError(f'{path}: each structure axis must be 1..48; split the master first')
    if 'palettes' in root or root.get('entities'):
        raise ValueError(f'{path}: multiple palettes/entities are not supported')
    palette = [state_key(v) for v in root['palette']]
    if not palette:
        raise ValueError(f'{path}: empty palette')
    blocks = {}
    seen = set()
    for block in root['blocks']:
        p = xyz([int(v) for v in block['pos']])
        index = int(block['state'])
        if p in seen or any(not 0 <= p[i] < size[i] for i in range(3)):
            raise ValueError(f'{path}: duplicate/out-of-bounds position {p}')
        if not 0 <= index < len(palette) or 'nbt' in block:
            raise ValueError(f'{path}: invalid palette index or block entity at {p}')
        seen.add(p)
        if palette[index] != AIR:
            blocks[p] = palette[index]
    return size, blocks


def write_structure(path, size, blocks, sparse=False):
    palette = list(dict.fromkeys(([AIR] if not sparse else []) + list(blocks.values()))) or [AIR]
    indices = {v: i for i, v in enumerate(palette)}
    points = sorted(blocks) if sparse else positions(size)
    root = nbt.File({
        'DataVersion': nbt.Int(DATA_VERSION),
        'size': nbt.List[nbt.Int](size),
        'palette': nbt.List[nbt.Compound]([state_tag(v) for v in palette]),
        'blocks': nbt.List[nbt.Compound]([
            nbt.Compound({'pos': nbt.List[nbt.Int](p), 'state': nbt.Int(indices[blocks.get(p, AIR)])})
            for p in points]),
        'entities': nbt.List[nbt.Compound]([]),
    })
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    root.save(path, gzipped=True)
    if read_structure(path) != (tuple(size), blocks):
        raise ValueError(f'{path}: structure readback mismatch')


def packed(values, bits):
    """1.16+ padded longs: entries never straddle a 64-bit word."""
    per_long = 64 // bits
    words = []
    for start in range(0, len(values), per_long):
        word = sum(int(v) << (bits * i) for i, v in enumerate(values[start:start + per_long]))
        words.append(word if word < (1 << 63) else word - (1 << 64))
    return nbt.LongArray(words)


def unpacked(data, count, bits):
    per_long = 64 // bits
    if len(data) != math.ceil(count / per_long):
        raise ValueError('Invalid packed array length')
    mask = (1 << bits) - 1
    return [(int(data[i // per_long]) & ((1 << 64) - 1)) >> ((i % per_long) * bits) & mask
            for i in range(count)]


def make_chunk(cx, cz, parts):
    sections = []
    for sy in range(-4, 20):
        # Flat layers: bedrock -64, dirt -63..62, grass 63; origin is normally Y=64.
        values = []
        for ly in range(16):
            y = sy * 16 + ly
            name = 'bedrock' if y == -64 else 'dirt' if y < 63 else 'grass_block' if y == 63 else 'air'
            values.extend([(f'minecraft:{name}', ())] * 256)
        for part in parts:
            ox, oy, oz = part['world_origin']
            sx, sh, sz = part['size']
            for y in range(max(oy, sy * 16), min(oy + sh, sy * 16 + 16)):
                for z in range(max(oz, cz * 16), min(oz + sz, cz * 16 + 16)):
                    for x in range(max(ox, cx * 16), min(ox + sx, cx * 16 + 16)):
                        index = (y % 16) * 256 + (z % 16) * 16 + x % 16
                        values[index] = part['blocks'].get((x - ox, y - oy, z - oz), AIR)
        palette = list(dict.fromkeys(values))
        indices = {v: i for i, v in enumerate(palette)}
        states = nbt.Compound({'palette': nbt.List[nbt.Compound]([state_tag(v) for v in palette])})
        if len(palette) > 1:
            states['data'] = packed([indices[v] for v in values], max(4, (len(palette) - 1).bit_length()))
        sections.append(nbt.Compound({
            'Y': nbt.Byte(sy), 'block_states': states,
            'biomes': nbt.Compound({'palette': nbt.List[nbt.String](['minecraft:plains'])}),
        }))
    return nbt.File({
        'DataVersion': nbt.Int(DATA_VERSION), 'xPos': nbt.Int(cx), 'zPos': nbt.Int(cz),
        'yPos': nbt.Int(-4), 'Status': nbt.String('minecraft:full'),
        'LastUpdate': nbt.Long(0), 'InhabitedTime': nbt.Long(0),
        'isLightOn': nbt.Byte(0), 'sections': nbt.List[nbt.Compound](sections),
        'Heightmaps': nbt.Compound({}),
        'structures': nbt.Compound({'starts': nbt.Compound({}), 'References': nbt.Compound({})}),
        'block_entities': nbt.List[nbt.Compound]([]),
        'block_ticks': nbt.List[nbt.Compound]([]), 'fluid_ticks': nbt.List[nbt.Compound]([]),
        'PostProcessing': nbt.List[nbt.List[nbt.Short]]([[] for _ in range(24)]),
    })


def write_region(path, chunks):
    """Write only a NEW region file. Caller stages the entire new world."""
    header = bytearray(8192)
    payloads = []
    offset = 2
    for (cx, cz), root in sorted(chunks.items()):
        stream = io.BytesIO()
        root.write(stream)
        compressed = zlib.compress(stream.getvalue())
        payload = struct.pack('>I', len(compressed) + 1) + b'\x02' + compressed
        sectors = math.ceil(len(payload) / 4096)
        if sectors > 255:
            raise ValueError('Chunk exceeds Anvil inline storage limit')
        slot = (cx % 32) + (cz % 32) * 32
        header[slot * 4:slot * 4 + 4] = (offset << 8 | sectors).to_bytes(4, 'big')
        header[4096 + slot * 4:4100 + slot * 4] = int(time.time()).to_bytes(4, 'big')
        payloads.append(payload.ljust(sectors * 4096, b'\0'))
        offset += sectors
    Path(path).write_bytes(bytes(header) + b''.join(payloads))


class WorldReader:
    def __init__(self, world, dimension='minecraft:overworld', *, region_root=None):
        self.world = Path(world)
        self.dimension = dimension
        self.region_root = dimension_directory(self.world, dimension) / 'region'
        if region_root is not None:
            self.region_root = Path(region_root)
        self.cache = OrderedDict()
        level = nbt.load(self.world / 'level.dat')['Data']
        if int(level.get('DataVersion', -1)) != DATA_VERSION:
            raise ValueError('Only Java 1.20.1 saves are supported')

    def chunk(self, cx, cz):
        if (cx, cz) in self.cache:
            self.cache.move_to_end((cx, cz))
            return self.cache[(cx, cz)]
        path = self.region_root / f'r.{cx // 32}.{cz // 32}.mca'
        with path.open('rb') as f:
            f.seek(((cx % 32) + (cz % 32) * 32) * 4)
            location = f.read(4)
            if len(location) != 4:
                raise ValueError(f'Truncated region header: {path}')
            sector, count = int.from_bytes(location[:3], 'big'), location[3]
            if sector < 2 or not count:
                raise ValueError(f'Missing mapped chunk ({cx}, {cz}); refusing to substitute air')
            f.seek(sector * 4096)
            length = int.from_bytes(f.read(4), 'big')
            compression = f.read(1)
            if not compression or not 1 <= length <= count * 4096 - 4:
                raise ValueError(f'Invalid chunk record: {path}')
            kind = compression[0]
            if kind & 128:
                data = (path.parent / f'c.{cx}.{cz}.mcc').read_bytes()
                kind &= 127
            else:
                data = f.read(length - 1)
                if len(data) != length - 1:
                    raise ValueError(f'Truncated chunk: {path}')
        if kind == 1:
            data = gzip.decompress(data)
        elif kind == 2:
            data = zlib.decompress(data)
        elif kind != 3:
            raise ValueError(f'Unsupported chunk compression {kind}')
        root = nbt.File.parse(io.BytesIO(data))
        if (int(root['xPos']), int(root['zPos'])) != (cx, cz) or int(root['DataVersion']) != DATA_VERSION:
            raise ValueError('Chunk coordinate/version mismatch')
        if str(root['Status']) not in ('full', 'minecraft:full'):
            raise ValueError(f'Mapped chunk ({cx}, {cz}) has not finished generation')
        sections = {}
        for section in root['sections']:
            sy = int(section['Y'])
            if sy in sections:
                raise ValueError('Duplicate chunk section')
            if 'block_states' not in section:
                continue  # Light-only sections outside build height.
            states = section['block_states']
            palette = [state_key(v) for v in states['palette']]
            if not palette:
                raise ValueError('Empty section palette')
            indices = [0] * 4096 if len(palette) == 1 else unpacked(
                states['data'], 4096, max(4, (len(palette) - 1).bit_length()))
            if any(v >= len(palette) for v in indices):
                raise ValueError('Section palette index out of bounds')
            sections[sy] = [palette[v] for v in indices]
        entities = {(int(v['x']), int(v['y']), int(v['z'])) for v in root.get('block_entities', [])}
        result = sections, entities
        self.cache[(cx, cz)] = result
        if len(self.cache) > 64:
            self.cache.popitem(last=False)
        return result

    def extract(self, origin, size):
        blocks = {}
        for p in positions(size):
            x, y, z = (origin[i] + p[i] for i in range(3))
            sections, entities = self.chunk(x // 16, z // 16)
            if (x, y, z) in entities:
                raise ValueError(f'Block entity at {(x, y, z)}; cannot export a SAODG structure')
            value = sections.get(y // 16)
            state = AIR if value is None else value[(y % 16) * 256 + (z % 16) * 16 + x % 16]
            if state != AIR:
                blocks[p] = state
        return blocks


def write_level(path, name, spawn):
    def noise(settings, biome):
        return nbt.Compound({'type': nbt.String('minecraft:noise'), 'settings': nbt.String(settings),
                             'biome_source': biome})
    def dimension(kind, generator):
        return nbt.Compound({'type': nbt.String(kind), 'generator': generator})
    flat = nbt.Compound({'type': nbt.String('minecraft:flat'), 'settings': nbt.Compound({
        'biome': nbt.String('minecraft:plains'), 'features': nbt.Byte(0), 'lakes': nbt.Byte(0),
        'structure_overrides': nbt.List[nbt.String]([]),
        'layers': nbt.List[nbt.Compound]([
            nbt.Compound({'height': nbt.Int(h), 'block': nbt.String(f'minecraft:{block}')})
            for h, block in [(1, 'bedrock'), (126, 'dirt'), (1, 'grass_block')]])})})
    dimensions = nbt.Compound({
        'minecraft:overworld': dimension('minecraft:overworld', flat),
        'minecraft:the_nether': dimension('minecraft:the_nether', noise('minecraft:nether', nbt.Compound({
            'type': nbt.String('minecraft:multi_noise'), 'preset': nbt.String('minecraft:nether')}))),
        'minecraft:the_end': dimension('minecraft:the_end', noise('minecraft:end', nbt.Compound({
            'type': nbt.String('minecraft:the_end')}))),
    })
    data = nbt.Compound({
        'DataVersion': nbt.Int(DATA_VERSION), 'version': nbt.Int(19133),
        'Version': nbt.Compound({'Id': nbt.Int(DATA_VERSION), 'Name': nbt.String('1.20.1'),
                                 'Series': nbt.String('main'), 'Snapshot': nbt.Byte(0)}),
        'LevelName': nbt.String(name), 'GameType': nbt.Int(1), 'allowCommands': nbt.Byte(1),
        'Difficulty': nbt.Byte(0), 'hardcore': nbt.Byte(0), 'initialized': nbt.Byte(1),
        'SpawnX': nbt.Int(spawn[0]), 'SpawnY': nbt.Int(spawn[1]), 'SpawnZ': nbt.Int(spawn[2]),
        'SpawnAngle': nbt.Float(0), 'Time': nbt.Long(0), 'DayTime': nbt.Long(6000),
        'LastPlayed': nbt.Long(int(time.time() * 1000)), 'clearWeatherTime': nbt.Int(1000000),
        'raining': nbt.Byte(0), 'thundering': nbt.Byte(0),
        'GameRules': nbt.Compound({k: nbt.String(v) for k, v in {
            'doDaylightCycle': 'false', 'doWeatherCycle': 'false', 'doMobSpawning': 'false',
            'randomTickSpeed': '0', 'spawnRadius': '0', 'doFireTick': 'false'}.items()}),
        'DataPacks': nbt.Compound({'Enabled': nbt.List[nbt.String](['vanilla']),
                                   'Disabled': nbt.List[nbt.String]([])}),
        'WorldGenSettings': nbt.Compound({'seed': nbt.Long(0), 'generate_features': nbt.Byte(0),
                                          'bonus_chest': nbt.Byte(0), 'dimensions': dimensions}),
    })
    nbt.File({'Data': data}).save(path, gzipped=True)
