
# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

from pathlib import Path
import tempfile
import unittest
from tools.compat.install_staged_pack import apply, rollback, digest


class StagedPackTest(unittest.TestCase):
    def test_changed_npc_prerequisite_prevents_any_installation(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder); scripts = target / "kubejs/server_scripts"; scripts.mkdir(parents=True)
            npc = scripts / "sao_npc.js"; npc.write_bytes(b"operator edit")
            jobs = [{"file": "kubejs/server_scripts/sao_ui_core.js", "before": None, "after": b"provider",
                     "requires": [{"file": "kubejs/server_scripts/sao_npc.js", "sha256": digest(b"reviewed NPC")}]}]
            receipt = target / "backup/receipt.json"
            with self.assertRaisesRegex(ValueError, "prerequisite changed"):
                apply(target, jobs, receipt)
            self.assertFalse(receipt.parent.exists())
            self.assertFalse((scripts / "sao_ui_core.js").exists())
            self.assertEqual(npc.read_bytes(), b"operator edit")

    def test_added_provider_rollback_preserves_its_existing_npc_dependency(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder); scripts = target / "kubejs/server_scripts"; scripts.mkdir(parents=True)
            npc = scripts / "sao_npc.js"; npc.write_bytes(b"original NPC")
            jobs = [{"file": "kubejs/server_scripts/sao_ui_core.js", "before": None, "after": b"provider",
                     "requires": [{"file": "kubejs/server_scripts/sao_npc.js", "sha256": digest(npc.read_bytes())}]}]
            receipt = target / "backup/receipt.json"; apply(target, jobs, receipt)
            self.assertEqual((scripts / "sao_ui_core.js").read_bytes(), b"provider")
            rollback(receipt)
            self.assertFalse((scripts / "sao_ui_core.js").exists())
            self.assertEqual(npc.read_bytes(), b"original NPC")

    def test_replacement_creation_and_old_jar_removal_restore_exactly(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder); (target / "mods").mkdir(); (target / "kubejs/server_scripts").mkdir(parents=True)
            (target / "mods/saodg-old.jar").write_bytes(b"old jar")
            (target / "kubejs/server_scripts/wallet.js").write_bytes(b"original\r\n")
            jobs = [{"file": "mods/saodg-old.jar", "before": b"old jar", "after": None},
                    {"file": "mods/saodg-new.jar", "before": None, "after": b"new jar"},
                    {"file": "kubejs/server_scripts/wallet.js", "before": b"original\r\n", "after": b"patched\n"}]
            receipt = target / "backup/receipt.json"; apply(target, jobs, receipt)
            self.assertFalse((target / "mods/saodg-old.jar").exists())
            rollback(receipt); rollback(receipt)
            self.assertEqual((target / "mods/saodg-old.jar").read_bytes(), b"old jar")
            self.assertFalse((target / "mods/saodg-new.jar").exists())
            self.assertEqual((target / "kubejs/server_scripts/wallet.js").read_bytes(), b"original\r\n")

    def test_manual_edit_prevents_all_restoration(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder); (target / "mods").mkdir()
            (target / "mods/saodg-old.jar").write_bytes(b"old")
            jobs = [{"file": "mods/saodg-old.jar", "before": b"old", "after": None},
                    {"file": "mods/saodg-new.jar", "before": None, "after": b"new"}]
            receipt = target / "backup/receipt.json"; apply(target, jobs, receipt)
            (target / "mods/saodg-new.jar").write_bytes(b"manual")
            with self.assertRaises(ValueError): rollback(receipt)
            self.assertFalse((target / "mods/saodg-old.jar").exists())
            self.assertEqual((target / "mods/saodg-new.jar").read_bytes(), b"manual")


if __name__ == "__main__": unittest.main()
