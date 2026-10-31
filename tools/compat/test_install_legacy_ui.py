
# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from tools.compat import install_legacy_ui as tool
class LegacyUiInstallTest(unittest.TestCase):
    def test_add_rollback_and_manual_edit_protection(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder).resolve(); path = target / tool.RELATIVE
            path.parent.mkdir(parents=True)
            payload = b"// pinned provider\n"; manifest = {"sha256": tool.digest(payload)}
            with patch.object(tool, "plan", return_value=(manifest, payload)):
                receipt = tool.apply(target, manifest, payload)
            self.assertEqual(path.read_bytes(), payload)
            path.write_bytes(b"// operator edit\n")
            with self.assertRaisesRegex(ValueError, "Manual edit"):
                tool.rollback(target, receipt)
            self.assertEqual(path.read_bytes(), b"// operator edit\n")
            path.write_bytes(payload); tool.rollback(target, receipt); tool.rollback(target, receipt)
            self.assertFalse(path.exists())
            self.assertEqual(json.loads(receipt.read_text())["state"], "ROLLED_BACK")

    def test_existing_file_and_changed_dependency_are_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder).resolve(); path = target / tool.RELATIVE
            path.parent.mkdir(parents=True); (path.parent / "sao_npc.js").write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "NPC baseline mismatch"):
                tool.plan(target)
            path.write_bytes(b"existing provider")
            payload = b"new"; manifest = {"sha256": tool.digest(payload)}
            with patch.object(tool, "plan", return_value=(manifest, payload)):
                with self.assertRaises(FileExistsError):
                    tool.apply(target, manifest, payload)
            self.assertEqual(path.read_bytes(), b"existing provider")


if __name__ == '__main__':
    unittest.main()
