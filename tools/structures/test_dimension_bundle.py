"""Offline save-overlay integration; no live server or save is modified."""
from pathlib import Path
import json
import shutil
import tempfile
import unittest
import zipfile

from tools.structures.dimension_bundle import DEFAULT_DIMENSION, build_bundle, region_chunks
from tools.structures.nbt_world import (WorldReader, dimension_directory, make_chunk,
                                       read_structure, write_region, write_structure)
from tools.structures.structure_world import create_world, export_world


STONE = ('minecraft:stone', ())
STAIR = ('minecraft:stone_brick_stairs', (('facing', 'east'), ('half', 'bottom'),
                                        ('shape', 'straight'), ('waterlogged', 'false')))


class DimensionBundleTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)

    def source_world(self):
        write_structure(self.base / 'body.nbt', (2, 2, 2), {(1, 0, 1): STAIR}, sparse=True)
        write_structure(self.base / 'walls.nbt', (2, 2, 2), {(0, 0, 0): STONE}, sparse=True)
        layout = {'format_version': 1, 'structures': [{'id': 'r001', 'origin': [0, 64, 0], 'parts': [
            {'id': 'p00', 'offset': [0, 0, 0], 'body_template': 'body.nbt', 'wall_template': 'walls.nbt'}]}]}
        return create_world(layout, self.base, self.base / 'source')

    def test_overlay_and_dimension_export_leave_overworld_intact(self):
        source = self.source_world()
        original_level = (source / 'level.dat').read_bytes()
        expected = WorldReader(source).extract((0, 64, 0), (2, 2, 2))
        bundle = build_bundle(source, self.base / 'bundle')
        overlay = bundle / 'overlay'
        target = dimension_directory(overlay, DEFAULT_DIMENSION)
        self.assertFalse((overlay / 'level.dat').exists())
        self.assertFalse((overlay / 'region').exists())
        self.assertEqual((source / 'level.dat').read_bytes(), original_level)
        self.assertEqual(WorldReader(source, region_root=target / 'region').extract((0, 64, 0), (2, 2, 2)), expected)
        for path in (target / 'region').glob('*.mca'):
            for root in region_chunks(path).values():
                for section in root['sections']:
                    self.assertEqual(list(section['biomes']['palette']), ['minecraft:the_void'])
        # Install into a disposable existing-world fixture whose OVERWORLD has different blocks.
        installed = self.base / 'server_world'
        installed.mkdir()
        shutil.copy2(source / 'level.dat', installed / 'level.dat')
        shutil.copy2(source / 'structure_map.json', installed / 'structure_map.json')
        (installed / 'region').mkdir()
        changed = {'world_origin': [0, 64, 0], 'size': [2, 2, 2],
                   'blocks': {(0, 0, 0): ('minecraft:gold_block', ())}}
        write_region(installed / 'region/r.0.0.mca', {(0, 0): make_chunk(0, 0, [changed])})
        shutil.copytree(overlay, installed, dirs_exist_ok=True)
        self.assertNotEqual(WorldReader(installed).extract((0, 64, 0), (2, 2, 2)), expected)
        output = export_world(installed, self.base / 'export', dimension=DEFAULT_DIMENSION)
        self.assertEqual(read_structure(output / 'runtime/parts/r001/p00.nbt')[1], expected)
        self.assertEqual(read_structure(output / 'delivery/r001/p00_walls.nbt')[1], {(0, 0, 0): STONE})
        self.assertEqual(json.loads((output / 'coordinates.json').read_text())['dimension'], DEFAULT_DIMENSION)
        with self.assertRaisesRegex(ValueError, 'does not match'):
            export_world(installed, self.base / 'wrong', map_path=dimension_directory(installed, DEFAULT_DIMENSION) / 'structure_map.json',
                         dimension='example:wrong')
        pack = overlay / 'datapacks/saodg_gallery_dimension'
        functions = pack / 'data/saodg_gallery/functions'
        tick = (functions / 'tick.mcfunction').read_text()
        self.assertIn(f'execute in {DEFAULT_DIMENSION}', tick)
        self.assertIn('distance=0..', tick)
        teleport = (functions / 'tp/r001.mcfunction').read_text()
        self.assertTrue(teleport.startswith(f'execute in {DEFAULT_DIMENSION} if entity @s[gamemode=creative] run tp '))
        self.assertIn('unless entity @s[gamemode=spectator] run tp @s -4 65 -4', teleport)
        with zipfile.ZipFile(bundle / 'SAODG_Registered_Gallery_Dimension.zip') as archive:
            self.assertIsNone(archive.testzip())
            self.assertTrue(all(name.startswith(('dimensions/', 'datapacks/')) for name in archive.namelist()))
            self.assertFalse(any(Path(name).name == 'level.dat' for name in archive.namelist()))

    def test_dimension_paths_and_vanilla_replacement_rejected(self):
        for dimension in ['../oops:x', 'example:../outside', 'example:/absolute', 'example:a//b', '..:escape']:
            with self.assertRaises(ValueError):
                dimension_directory(self.base, dimension)
        self.assertEqual(dimension_directory(self.base, 'minecraft:the_nether'), self.base / 'DIM-1')
        self.assertEqual(dimension_directory(self.base, 'minecraft:the_end'), self.base / 'DIM1')
        self.assertEqual(dimension_directory(self.base, 'example:a/b'), self.base / 'dimensions/example/a/b')
        source = self.source_world()
        with self.assertRaisesRegex(ValueError, 'new custom dimension'):
            build_bundle(source, self.base / 'bad_bundle', dimension='minecraft:overworld')


if __name__ == '__main__':
    unittest.main()
