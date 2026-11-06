import json
from pathlib import Path
import subprocess
import tempfile
import unittest
import zipfile

from tools.ci.release import is_prerelease, prepare, properties, release_notes, validate_tag


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / "gradle.properties").write_text(
            "mod_id=saodg\nmod_version=1.2.3-dev\nminecraft_version=1.20.1\nneoforge_version=47.1.106\n", encoding="utf-8")
        (self.root / "CHANGELOG.md").write_text(
            "# Changes\n\n## 1.2.3-dev — today\n\nThe new behavior.\n\n## 1.2.2\nOld behavior.\n", encoding="utf-8")

    def git(self, *args):
        return subprocess.check_output(["git", *args], cwd=self.root, stderr=subprocess.DEVNULL, text=True).strip()

    def repository(self):
        self.git("init")
        self.git("config", "user.name", "Fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.git("add", ".")
        self.git("-c", "commit.gpgSign=false", "commit", "-m", "fixture")

    def artifact(self, **options):
        lib = self.root / "build/libs"
        lib.mkdir(parents=True, exist_ok=True)
        source = self.root / "src/main/resources/data/saodg/structures/room.nbt"
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_bytes(b"fixture-template")
        with zipfile.ZipFile(lib / "saodg-1.2.3-dev.jar", "w") as jar:
            jar.writestr("META-INF/mods.toml", f'version="{options.get("version", "1.2.3-dev")}"')
            for name in ["mixins", "sao.mixins", "tacz.mixins", "ftb.mixins", "pfm.mixins", "refmap"]:
                jar.writestr(f"saodg.{name}.json", "{}")
            jar.writestr("assets/saodg/lang/zh_cn.json", "{}")
            jar.writestr("assets/saodg/lang/en_us.json", options.get("fallback", "{}"))
            jar.writestr("data/saodg/structures/room.nbt", b"fixture-template")
            if options.get("fixture"):
                jar.writestr("cn/saodg/packtest/Fixture.class", b"unsafe")
        results = self.root / "build/test-results/test"
        results.mkdir(parents=True, exist_ok=True)
        (results / "TEST-fixture.xml").write_text(
            '<testsuite name="fixture" tests="2" failures="0" errors="0" skipped="1">'
            '<testcase name="passed"/><testcase name="optional"><skipped/></testcase></testsuite>', encoding="utf-8")

    def test_tag_mismatch_lightweight_and_wrong_checkout_are_rejected(self):
        self.repository()
        with self.assertRaisesRegex(ValueError, "must equal"):
            validate_tag(self.root, "v9.9.9")
        self.git("tag", "v1.2.3-dev")
        with self.assertRaisesRegex(ValueError, "annotated"):
            validate_tag(self.root, "v1.2.3-dev")
        self.git("tag", "-d", "v1.2.3-dev")
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v1.2.3-dev", "-m", "fixture")
        self.assertEqual(validate_tag(self.root, "v1.2.3-dev")["prerelease"], "true")
        (self.root / "next.txt").write_text("next")
        self.git("add", ".")
        self.git("-c", "commit.gpgSign=false", "commit", "-m", "next")
        with self.assertRaisesRegex(ValueError, "Checkout"):
            validate_tag(self.root, "v1.2.3-dev")

    def test_two_component_release_tag_matches_the_requested_version(self):
        path = self.root / "gradle.properties"
        path.write_text(path.read_text().replace("1.2.3-dev", "6.1"), encoding="utf-8")
        self.repository()
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v6.1", "-m", "fixture")
        self.assertEqual(validate_tag(self.root, "v6.1")["version"], "6.1")
        self.assertEqual(validate_tag(self.root, "v6.1")["prerelease"], "false")
        for invalid in ["6", "6.1.0.0", "6.1.", "6.1beta-bad"]:
            path.write_text(path.read_text().replace(properties(self.root)["mod_version"], invalid), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Invalid mod version"):
                properties(self.root)
            path.write_text(path.read_text().replace(invalid, "6.1"), encoding="utf-8")

    def test_notes_are_one_exact_version_section(self):
        notes = release_notes(self.root, "1.2.3-dev")
        self.assertIn("The new behavior", notes)
        self.assertNotIn("Old behavior", notes)
        with self.assertRaisesRegex(ValueError, "Missing"):
            release_notes(self.root, "1.2.3")

    def test_compact_beta_tag_is_validated_as_prerelease(self):
        path = self.root / "gradle.properties"
        path.write_text(path.read_text().replace("1.2.3-dev", "0.5beta"), encoding="utf-8")
        self.assertEqual(properties(self.root)["mod_version"], "0.5beta")
        self.repository()
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v0.5beta", "-m", "fixture")
        self.assertEqual(validate_tag(self.root, "v0.5beta")["prerelease"], "true")
        for version, expected in [("1.2.3", False), ("1.2.3+build-meta", False),
                                  ("1.2.3-beta.1", True), ("0.5beta", True)]:
            with self.subTest(version=version):
                self.assertEqual(is_prerelease(version), expected)

    def test_package_selects_primary_and_reports_optional_skips(self):
        self.repository()
        self.artifact()
        (self.root / "build/libs/saodg-1.2.3-dev-pack-acceptance.jar").write_bytes(b"not a release")
        out = self.root / "artifacts"
        report = prepare(self.root, out)
        self.assertEqual(report["neoforge"], "47.1.106")
        self.assertNotIn("forge", report)
        self.assertEqual(report["junit"]["skipped"], 1)
        self.assertEqual(len(list(out.glob("*.jar"))), 1)
        self.assertEqual(json.loads((out / "verification.json").read_text())["sha256"], report["sha256"])
        with self.assertRaisesRegex(ValueError, "new directory"):
            prepare(self.root, out)

    def test_patch_beta_tag_is_validated_as_prerelease(self):
        path = self.root / "gradle.properties"
        path.write_text(path.read_text().replace("1.2.3-dev", "0.5.1beta"), encoding="utf-8")
        self.assertEqual(properties(self.root)["mod_version"], "0.5.1beta")
        self.repository()
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v0.5.1beta", "-m", "fixture")
        self.assertEqual(validate_tag(self.root, "v0.5.1beta")["prerelease"], "true")

    def test_package_rejects_version_fixtures_and_language_drift_before_writing(self):
        for options, error in [({"version": "0.0.0"}, "version"), ({"fixture": True}, "fixtures"),
                               ({"fallback": '{"changed":true}'}, "language")]:
            with self.subTest(options=options):
                # Rewrite only this fixture's synthetic JAR; no real build output is involved.
                self.artifact(**options)
                with self.assertRaisesRegex(ValueError, error):
                    prepare(self.root, self.root / "artifacts")
                self.assertFalse((self.root / "artifacts").exists())
