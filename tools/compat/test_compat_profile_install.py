"""Temporary-directory tests; no Minecraft files are touched."""

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

from pathlib import Path
import json
import tempfile
import unittest
from tools.compat.compat_profile_install import install, rollback, inside, script_name


class CompatInstallTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.prepared = []
        for name in ("one", "two"):
            relative = "kubejs/server_scripts/" + name + ".js"
            path = self.root / relative; path.parent.mkdir(parents=True, exist_ok=True)
            before = ("// " + name + "\r\n").encode(); after = before + b"// installed\n"
            path.write_bytes(before)
            self.prepared.append({"file": relative, "before": before, "after": after})
        self.receipt = self.root / "validation-history/install-test/receipt.json"

    def test_install_and_repeated_rollback_restore_exact_original_bytes(self):
        install(self.root, self.prepared, self.receipt)
        self.assertEqual(json.loads(self.receipt.read_text())["state"], "APPLIED")
        rollback(self.root, self.receipt); rollback(self.root, self.receipt)
        for item in self.prepared:
            self.assertEqual((self.root / item["file"]).read_bytes(), item["before"])

    def test_changed_baseline_prevents_all_writes(self):
        (self.root / self.prepared[1]["file"]).write_bytes(b"manual")
        with self.assertRaises(ValueError):
            install(self.root, self.prepared, self.receipt)
        self.assertFalse(self.receipt.parent.exists())
        self.assertEqual((self.root / self.prepared[0]["file"]).read_bytes(), self.prepared[0]["before"])

    def test_manual_edit_or_corrupt_backup_prevents_all_rollback_writes(self):
        install(self.root, self.prepared, self.receipt)
        second = self.root / self.prepared[1]["file"]; second.write_bytes(b"manual")
        with self.assertRaises(ValueError):
            rollback(self.root, self.receipt)
        self.assertEqual((self.root / self.prepared[0]["file"]).read_bytes(), self.prepared[0]["after"])
        second.write_bytes(self.prepared[1]["after"])
        (self.receipt.parent / "1.original").write_bytes(b"corrupt")
        with self.assertRaises(ValueError):
            rollback(self.root, self.receipt)
        self.assertEqual((self.root / self.prepared[0]["file"]).read_bytes(), self.prepared[0]["after"])

    def test_partial_prepared_install_is_recoverable(self):
        install(self.root, self.prepared, self.receipt)
        state = json.loads(self.receipt.read_text()); state["state"] = "PREPARED"
        self.receipt.write_text(json.dumps(state))
        (self.root / self.prepared[0]["file"]).write_bytes(self.prepared[0]["before"])
        rollback(self.root, self.receipt)
        for item in self.prepared:
            self.assertEqual((self.root / item["file"]).read_bytes(), item["before"])

    def test_paths_cannot_escape_or_restore_world_files(self):
        with self.assertRaises(ValueError): inside(self.root, "../outside.js")
        self.assertFalse(script_name("kubejs/server_scripts/../../world.js"))
        install(self.root, self.prepared, self.receipt)
        state = json.loads(self.receipt.read_text()); state["files"][0]["file"] = "world/data.dat"
        self.receipt.write_text(json.dumps(state))
        with self.assertRaises(ValueError): rollback(self.root, self.receipt)


if __name__ == "__main__":
    unittest.main()
