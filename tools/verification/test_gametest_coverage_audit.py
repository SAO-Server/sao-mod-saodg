"""Unit tests for GameTest namespace coverage auditing."""
from __future__ import annotations

from pathlib import Path
import tempfile
import unittest

from tools.verification.gametest_coverage_audit import ROOT, audit


class GameTestCoverageAuditTest(unittest.TestCase):
    def _write(self, root: Path, rel: str, content: str | bytes) -> None:
        target = root / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(content, bytes):
            target.write_bytes(content)
        else:
            target.write_text(content, encoding="utf-8")

    def _scaffold(self, root: Path, default_ns: str = "${mod_id}", ci_ns: str = "saodg_feat") -> None:
        self._write(
            root,
            "build.gradle",
            f'def defaultTestNamespaces = "{default_ns}"\n'
            "if (!providers.gradleProperty('gameTestExcludeTraversal').isPresent()) { defaultTestNamespaces += ',saodg_traversal' }\n",
        )
        self._write(
            root,
            ".github/workflows/ci.yml",
            f"args+=('-PgameTestNamespaces={ci_ns}')\n"
            "args+=('-PgameTestNamespaces=saodg_traversal')\n",
        )
        self._write(
            root,
            "src/gameTest/java/cn/saodg/CoreGameTest.java",
            '@GameTestHolder(Saodg.MOD_ID)\n'
            'public final class CoreGameTest {\n'
            '    @GameTest(template = "empty")\n'
            '    public static void corePass(GameTestHelper helper) {}\n'
            '}\n',
        )
        self._write(root, "src/gameTest/resources/data/saodg/structures/empty.nbt", b"nbt")
        self._write(
            root,
            "src/gameTest/java/cn/saodg/FeatGameTest.java",
            '@GameTestHolder("saodg_feat")\n'
            'public final class FeatGameTest {\n'
            '    @GameTest(template = "empty")\n'
            '    public static void featPass(GameTestHelper helper) {}\n'
            '}\n',
        )
        self._write(root, "src/gameTest/resources/data/saodg_feat/structures/empty.nbt", b"nbt")
        self._write(
            root,
            "src/gameTest/java/cn/saodg/TraversalGameTest.java",
            '@GameTestHolder("saodg_traversal")\n'
            'public final class TraversalGameTest {\n'
            '    @GameTest(template = "empty")\n'
            '    public static void traversalPass(GameTestHelper helper) {}\n'
            '}\n',
        )
        self._write(root, "src/gameTest/resources/data/saodg_traversal/structures/empty.nbt", b"nbt")

    def test_repository_achieves_complete_namespace_coverage(self) -> None:
        report = audit(ROOT)
        self.assertEqual(report["errors"], [], f"Unexpected audit errors: {report['errors']}")
        self.assertEqual(report["unscheduled_namespaces"], [])
        self.assertGreaterEqual(report["discovered_namespaces"], 48)
        self.assertEqual(
            report["scheduled_namespaces"] + len(report["opt_in_excluded_namespaces"]),
            report["discovered_namespaces"],
        )

    def test_detects_silently_skipped_namespace(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._scaffold(root)
            self._write(
                root,
                "src/gameTest/java/cn/saodg/ForgottenGameTest.java",
                '@GameTestHolder("saodg_forgotten")\n'
                'public final class ForgottenGameTest {\n'
                '    @GameTest(template = "empty")\n'
                '    public static void neverRun(GameTestHelper helper) {}\n'
                '}\n',
            )
            self._write(root, "src/gameTest/resources/data/saodg_forgotten/structures/empty.nbt", b"nbt")
            report = audit(root, opt_in_exclusions={})
            self.assertEqual(report["unscheduled_namespaces"], ["saodg_forgotten"])
            self.assertTrue(any("Unscheduled GameTest namespace saodg_forgotten" in e for e in report["errors"]))

    def test_detects_phantom_namespace_and_missing_template(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._scaffold(root, default_ns="${mod_id},saodg_ghost")
            (root / "src/gameTest/resources/data/saodg_feat/structures/empty.nbt").unlink()
            report = audit(root, opt_in_exclusions={})
            self.assertTrue(any("saodg_ghost" in e for e in report["errors"]))
            self.assertTrue(any("Missing GameTest template for saodg_feat:featPass" in e for e in report["errors"]))


if __name__ == "__main__":
    unittest.main()
