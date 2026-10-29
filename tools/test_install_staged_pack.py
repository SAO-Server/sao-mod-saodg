from pathlib import Path
import tempfile
import unittest
from install_staged_pack import apply, rollback


class StagedPackTest(unittest.TestCase):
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
