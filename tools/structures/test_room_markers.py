"""Regression checks for authoring-marker conversion."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import nbtlib as nbt


class RoomMarkersTest(unittest.TestCase):
    def test_loot_and_secret_export_preserves_source_and_unrelated_nbt(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            source = root / 'room.nbt'
            structure = nbt.File({
                'size': nbt.List[nbt.Int]([3, 2, 2]),
                'palette': nbt.List[nbt.Compound]([
                    nbt.Compound({'Name': nbt.String(name)}) for name in
                    ['minecraft:brown_concrete', 'minecraft:lime_concrete', 'minecraft:stone']]),
                'blocks': nbt.List[nbt.Compound]([
                    nbt.Compound({'pos': nbt.List[nbt.Int]([index, 0, 0]), 'state': nbt.Int(index)})
                    for index in range(3)]),
                'author_note': nbt.String('keep'),
                'entities': nbt.List[nbt.Compound]([]),
            })
            structure.save(source, gzipped=True)
            original = source.read_bytes()
            output = root / 'export'
            result = subprocess.run([sys.executable, str(Path(__file__).with_name('room_markers.py')),
                str(source), '--output', str(output), '--replace', '--offset', '48', '0', '0'],
                capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr)
            cleaned = nbt.load(output / 'cleaned.nbt')
            self.assertEqual(original, source.read_bytes())
            self.assertEqual('keep', str(cleaned['author_note']))
            chest, secret, stone = cleaned['blocks']
            self.assertEqual('saodg:chests/secret', str(chest['nbt']['LootTable']))
            self.assertEqual('minecraft:chest', str(cleaned['palette'][int(chest['state'])]['Name']))
            self.assertEqual('minecraft:lodestone', str(cleaned['palette'][int(secret['state'])]['Name']))
            self.assertEqual(2, int(stone['state']))
            manifest = json.loads((output / 'markers.json').read_text(encoding='utf-8'))
            self.assertEqual([[48, 0, 0]], manifest['loot_chests'])
            self.assertEqual([[49, 0, 0]], manifest['room_fields']['secrets'])


if __name__ == '__main__':
    unittest.main()
