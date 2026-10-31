"""File-level integration tests; no Minecraft process or live save is changed."""

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

import io
import gzip
import json
from pathlib import Path
import struct
import tempfile
import unittest
import zlib

import nbtlib as nbt

from tools.structures.nbt_world import (WorldReader, make_chunk, packed, read_structure, read_structure_tags,
                       unpacked, write_region, write_structure)
from tools.structures.structure_world import create_world, export_world


STONE = ('minecraft:stone', ())
STAIR = ('minecraft:stone_brick_stairs', (('facing', 'east'), ('half', 'bottom'),
                                        ('shape', 'straight'), ('waterlogged', 'false')))


class StructureWorldTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)

    def layout(self, origin=(-17, 79, -513), layered=True):
        size = (20, 3, 4)
        colors = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray',
                  'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
        blocks = {(x, 0, 0): (f'minecraft:{color}_concrete', ()) for x, color in enumerate(colors)}
        blocks.update({(16, 0, 0): STAIR, (17, 0, 0): ('minecraft:glass', ()),
                       (18, 0, 0): ('minecraft:dirt', ()), (19, 0, 0): STONE,
                       (0, 2, 3): STONE})
        walls = {(19, 0, 0): blocks.pop((19, 0, 0))}
        write_structure(self.base / 'body.nbt', size, blocks, sparse=True)
        write_structure(self.base / 'walls.nbt', size, walls, sparse=True)
        write_structure(self.base / 'full.nbt', size, {**blocks, **walls})
        part = {'id': 'p00', 'offset': [0, 0, 0]}
        if layered:
            part.update(body_template='body.nbt', wall_template='walls.nbt')
        else:
            part['template'] = 'full.nbt'
        return {'format_version': 1, 'structures': [
            {'id': 'sample', 'origin': list(origin), 'parts': [part]}]}, {**blocks, **walls}

    def test_padded_five_bit_longs_known_boundary(self):
        values = list(range(20)) * 205
        words = packed(values, 5)
        # Twelve five-bit entries per long, four high padding bits; index 12 starts a new word.
        self.assertEqual(int(words[0]), sum(v * 32 ** i for i, v in enumerate(range(12))))
        self.assertEqual(int(words[1]) & 31, 12)
        self.assertEqual(unpacked(words, len(values), 5), values)

    def test_layers_states_negative_regions_and_air_roundtrip(self):
        layout, expected = self.layout()
        world = create_world(layout, self.base, self.base / 'world')
        self.assertTrue((world / 'region' / 'r.-1.-2.mca').exists())
        reader = WorldReader(world)
        self.assertEqual(reader.extract((-17, 79, -513), (20, 3, 4)), expected)
        # Generated but unmapped terrain remains flat, and missing *sections* in a full chunk are air.
        terrain = reader.extract((-20, 63, -516), (1, 2, 1))
        self.assertEqual(terrain, {(0, 0, 0): ('minecraft:grass_block', ())})
        output = export_world(world, self.base / 'export')
        self.assertEqual(read_structure(output / 'runtime/parts/sample/p00.nbt')[1], expected)
        body = read_structure(output / 'delivery/sample/p00_body.nbt')[1]
        walls = read_structure(output / 'delivery/sample/p00_walls.nbt')[1]
        self.assertFalse(body.keys() & walls.keys())
        self.assertEqual({**body, **walls}, expected)
        self.assertEqual(len(list((output / 'delivery').rglob('*.nbt'))), 2)
        # A reusable layout refers to the new output files, not the old input paths.
        regenerated = create_world(json.loads((output / 'layout.json').read_text(encoding='utf-8')),
                                   output, self.base / 'world2')
        self.assertEqual(WorldReader(regenerated).extract((-17, 79, -513), (20, 3, 4)), expected)

    def test_export_reads_edits_and_retains_wall_ownership(self):
        layout, _ = self.layout(origin=(0, 64, 0))
        world = create_world(layout, self.base, self.base / 'world')
        # Replace a generated region with a simulated game save: old wall repainted, new block added.
        edited = {(19, 0, 0): ('minecraft:gold_block', ()), (18, 1, 0): STAIR}
        part = {'world_origin': [0, 64, 0], 'size': [20, 3, 4], 'blocks': edited}
        write_region(world / 'region/r.0.0.mca', {(cx, 0): make_chunk(cx, 0, [part]) for cx in (0, 1)})
        output = export_world(world, self.base / 'export')
        self.assertEqual(read_structure(output / 'delivery/sample/p00_walls.nbt')[1],
                         {(19, 0, 0): ('minecraft:gold_block', ())})
        self.assertEqual(read_structure(output / 'delivery/sample/p00_body.nbt')[1], {(18, 1, 0): STAIR})

    def test_missing_chunk_does_not_export_air(self):
        layout, _ = self.layout(origin=(0, 64, 0))
        world = create_world(layout, self.base, self.base / 'world')
        region = world / 'region/r.0.0.mca'
        with region.open('r+b') as stream:
            stream.write(b'\0\0\0\0')
        output = self.base / 'export'
        with self.assertRaisesRegex(ValueError, 'Missing mapped chunk'):
            export_world(world, output)
        self.assertFalse(output.exists())

    def test_block_entity_in_mapped_box_rejected(self):
        layout, _ = self.layout(origin=(0, 64, 0))
        world = create_world(layout, self.base, self.base / 'world')
        chunk = make_chunk(0, 0, [])
        chunk['block_entities'] = nbt.List[nbt.Compound]([
            nbt.Compound({'x': nbt.Int(0), 'y': nbt.Int(64), 'z': nbt.Int(0),
                          'id': nbt.String('minecraft:chest')})])
        write_region(world / 'region/r.0.0.mca', {(0, 0): chunk})
        with self.assertRaisesRegex(ValueError, 'Block entity'):
            export_world(world, self.base / 'export')

    def test_overwrite_overlap_and_path_traversal_rejected(self):
        layout, _ = self.layout()
        output = create_world(layout, self.base, self.base / 'world')
        original = (output / 'level.dat').read_bytes()
        with self.assertRaisesRegex(ValueError, 'already exists'):
            create_world(layout, self.base, output)
        self.assertEqual((output / 'level.dat').read_bytes(), original)
        duplicate = dict(layout['structures'][0]['parts'][0], id='p01')
        layout['structures'][0]['parts'].append(duplicate)
        with self.assertRaisesRegex(ValueError, 'Overlapping'):
            create_world(layout, self.base, self.base / 'overlap')
        mapping = json.loads((output / 'structure_map.json').read_text(encoding='utf-8'))
        mapping['parts'][0]['structure_id'] = '../escape'
        (output / 'structure_map.json').write_text(json.dumps(mapping), encoding='utf-8')
        with self.assertRaisesRegex(ValueError, 'Invalid identifier'):
            export_world(output, self.base / 'export')

    def test_unlayered_offset_and_positive_region(self):
        layout, expected = self.layout(origin=(510, 64, 510), layered=False)
        layout['structures'][0]['parts'][0]['offset'] = [48, 0, 48]
        world = create_world(layout, self.base, self.base / 'world')
        self.assertEqual(WorldReader(world).extract((558, 64, 558), (20, 3, 4)), expected)
        output = export_world(world, self.base / 'export')
        self.assertFalse((output / 'delivery').exists())
        runtime = nbt.load(output / 'runtime/parts/sample/p00.nbt')
        self.assertEqual(len(runtime['blocks']), 20 * 3 * 4)
        self.assertEqual(json.loads((output / 'layout.json').read_text(encoding='utf-8'))
                         ['structures'][0]['parts'][0]['offset'], [48, 0, 48])

    def test_l_shape_preserves_three_parts_without_filling_missing_cell(self):
        write_structure(self.base / 'body.nbt', (48, 8, 48), {(24, 0, 24): STAIR}, sparse=True)
        write_structure(self.base / 'walls.nbt', (48, 8, 48), {(0, 1, 0): STONE}, sparse=True)
        specs = [{'id': pid, 'offset': offset, 'body_template': 'body.nbt', 'wall_template': 'walls.nbt'}
                 for pid, offset in [('p00', [0, 0, 0]), ('p10', [48, 0, 0]), ('p01', [0, 0, 48])]]
        layout = {'format_version': 1, 'structures': [{'id': 'elbow', 'origin': [0, 64, 0], 'parts': specs}]}
        world = create_world(layout, self.base, self.base / 'world')
        output = export_world(world, self.base / 'export')
        self.assertEqual(len(list((output / 'delivery').rglob('*.nbt'))), 6)
        self.assertEqual(len(list((output / 'runtime').rglob('*.nbt'))), 3)
        self.assertFalse((output / 'runtime/parts/elbow/p11.nbt').exists())
        self.assertEqual(WorldReader(world).extract((48, 64, 48), (16, 8, 16)), {})
        with self.assertRaisesRegex(ValueError, 'Missing mapped chunk'):
            WorldReader(world).extract((64, 64, 64), (1, 1, 1))
        new_parts = json.loads((output / 'layout.json').read_text(encoding='utf-8'))['structures'][0]['parts']
        self.assertEqual([p['offset'] for p in new_parts], [p['offset'] for p in specs])

    def test_input_entities_and_layer_overlap_rejected(self):
        layout, _ = self.layout(layered=False)
        root = nbt.load(self.base / 'full.nbt')
        root['entities'] = nbt.List[nbt.Compound]([nbt.Compound({'id': nbt.String('minecraft:pig')})])
        root.save(self.base / 'full.nbt', gzipped=True)
        with self.assertRaisesRegex(ValueError, 'entities'):
            create_world(layout, self.base, self.base / 'world')
        layout, _ = self.layout(layered=True)
        layout['structures'][0]['parts'][0]['wall_template'] = 'body.nbt'
        with self.assertRaisesRegex(ValueError, 'overlapping blocks'):
            create_world(layout, self.base, self.base / 'world')

    def test_large_gallery_budget_and_selected_export(self):
        layout, _ = self.layout(origin=(0, 64, 0))
        second = dict(layout['structures'][0], id='other', origin=[192, 64, 0])
        layout['structures'].append(second)
        with self.assertRaisesRegex(ValueError, 'increase --max-chunks'):
            create_world(layout, self.base, self.base / 'small', max_chunks=1)
        world = create_world(layout, self.base, self.base / 'world', max_chunks=100)
        output = export_world(world, self.base / 'export', structure_ids=['other'])
        self.assertTrue((output / 'runtime/parts/other/p00.nbt').exists())
        self.assertFalse((output / 'runtime/parts/sample').exists())
        with self.assertRaisesRegex(ValueError, 'Unknown structure IDs'):
            export_world(world, self.base / 'unknown', structure_ids=['missing'])

    def test_fast_structure_reader_rejects_truncation_and_duplicate_positions(self):
        self.layout()
        source = self.base / 'full.nbt'
        raw = gzip.decompress(source.read_bytes())
        broken = self.base / 'truncated.nbt'
        broken.write_bytes(raw[:-8])
        with self.assertRaisesRegex(ValueError, 'truncated NBT'):
            read_structure_tags(broken)
        root = nbt.load(source)
        root['blocks'].append(root['blocks'][0])
        root.save(self.base / 'duplicate.nbt', gzipped=True)
        with self.assertRaisesRegex(ValueError, 'duplicate/out-of-bounds'):
            read_structure(self.base / 'duplicate.nbt')

    def test_chunk_from_external_zlib_and_single_palette_section(self):
        # Handcrafted Anvil chunk independent of make_chunk, using a game-style singleton palette.
        layout, _ = self.layout(origin=(0, 64, 0))
        world = create_world(layout, self.base, self.base / 'world')
        root = nbt.File({'DataVersion': nbt.Int(3465), 'xPos': nbt.Int(0), 'zPos': nbt.Int(0),
                         'Status': nbt.String('minecraft:full'), 'sections': nbt.List[nbt.Compound]([
                             nbt.Compound({'Y': nbt.Byte(4), 'block_states': nbt.Compound({
                                 'palette': nbt.List[nbt.Compound]([
                                     nbt.Compound({'Name': nbt.String('minecraft:diamond_block')})])})})])})
        raw = io.BytesIO()
        root.write(raw)
        compressed = zlib.compress(raw.getvalue())
        (world / 'region/c.0.0.mcc').write_bytes(compressed)
        header = bytearray(8192)
        header[:4] = bytes([0, 0, 2, 1])
        payload = struct.pack('>I', 1) + bytes([128 | 2])
        (world / 'region/r.0.0.mca').write_bytes(header + payload.ljust(4096, b'\0'))
        self.assertEqual(WorldReader(world).extract((0, 64, 0), (1, 1, 1)),
                         {(0, 0, 0): ('minecraft:diamond_block', ())})


if __name__ == '__main__':
    unittest.main()
