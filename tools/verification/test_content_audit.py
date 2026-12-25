import json
from pathlib import Path
import unittest

from tools.verification.content_audit import check_geometry


class CellSizeTest(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[2]
        self.room = json.loads((root / "src/gameTest/resources/data/saodg/compact_test.json").read_text(encoding="utf-8"))

    def test_compact_multi_cell_room(self):
        self.assertEqual(check_geometry(self.room, 32), 33)
        with self.assertRaises(ValueError):
            check_geometry(self.room, 48)

    def test_internal_door_rejected(self):
        port = self.room["ports"][0]
        port["min"][0] = port["max"][0] = 31
        with self.assertRaises(ValueError):
            check_geometry(self.room, 32)

    def test_shifted_door(self):
        self.room["door_y"] = 3
        with self.assertRaises(ValueError):
            check_geometry(self.room, 32)
        for port in self.room["ports"]:
            port["min"][1] += 1
            port["max"][1] += 1
        self.assertEqual(check_geometry(self.room, 32), 33)
