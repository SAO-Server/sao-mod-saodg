import json
import hashlib
from pathlib import Path
import subprocess
import tempfile
import unittest
import zipfile

from tools.ci.release import is_prerelease, prepare, properties, release_notes, validate_tag
from tools.compat.story_access_manifest import BASE, KNOWN_OWNERS, PREFIX, TARGET, verify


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
        self.git("init", "-b", "main")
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
        reward_pack = self.root / "serverpacks/saodg_rewards"
        reward_profile = reward_pack / "data/saodg/reward_profiles/ruins_01.json"
        reward_profile.parent.mkdir(parents=True, exist_ok=True)
        reward_profile.write_bytes(b'{"schema_version": 3}')
        (reward_pack / "pack.mcmeta").write_bytes(b'{"pack": {"pack_format": 15}}')
        (reward_pack / "README.md").write_bytes(b"Server instructions")
        with zipfile.ZipFile(lib / "saodg-1.2.3-dev.jar", "w") as jar:
            jar.writestr("META-INF/mods.toml", f'version="{options.get("version", "1.2.3-dev")}"')
            for name in ["mixins", "sao.mixins", "tacz.mixins", "ftb.mixins", "pfm.mixins", "refmap"]:
                jar.writestr(f"saodg.{name}.json", json.dumps({'mixins':['SaoStoryFloorAccessMixin']}) if name=='sao.mixins' else "{}")
            if not options.get('missing_story'):
                jar.writestr(BASE+'StoryFloorAccess.class', (' '.join([PREFIX,TARGET,*KNOWN_OWNERS])).encode())
                jar.writestr(BASE+'SaoHookStatus.class', b'fixture')
                jar.writestr(BASE+'SaoProviders.class', b'story-floor-access')
                jar.writestr(BASE+'mixin/SaoStoryFloorAccessMixin.class', b'HOOKS_OBSERVED unlocked')
            jar.writestr("assets/saodg/lang/zh_cn.json", options.get("zh_cn", "{}"))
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

    def test_unmerged_branch_tag_is_rejected_by_main_ancestor_guard(self):
        self.repository()
        self.git("checkout", "-b", "codex/offline-v8")
        path = self.root / "gradle.properties"
        path.write_text(path.read_text().replace("1.2.3-dev", "8.0"), encoding="utf-8")
        self.git("add", ".")
        self.git("-c", "commit.gpgSign=false", "commit", "-m", "unmerged 8.0")
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v8.0", "-m", "offline release")
        with self.assertRaisesRegex(ValueError, "not an ancestor of refs/heads/main"):
            validate_tag(self.root, "v8.0")
        self.git("checkout", "main")
        self.git("merge", "--ff-only", "codex/offline-v8")
        (self.root / "post-release.txt").write_text("after", encoding="utf-8")
        self.git("add", ".")
        self.git("-c", "commit.gpgSign=false", "commit", "-m", "post-release commit on main")
        self.git("checkout", "refs/tags/v8.0")
        validated = validate_tag(self.root, "v8.0")
        self.assertEqual(validated["version"], "8.0")
        self.assertEqual(validated["prerelease"], "false")

    def test_detached_checkout_validates_origin_main_and_fails_closed_without_main(self):
        self.repository()
        main_sha = self.git("rev-parse", "main")
        self.git("checkout", "-b", "side")
        (self.root / "side.txt").write_text("side", encoding="utf-8")
        self.git("add", ".")
        self.git("-c", "commit.gpgSign=false", "commit", "-m", "side commit")
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v1.2.3-dev", "-m", "side tag")
        self.git("update-ref", "refs/remotes/origin/main", main_sha)
        self.git("checkout", "--detach", "refs/tags/v1.2.3-dev")
        self.git("branch", "-D", "main")
        with self.assertRaisesRegex(ValueError, "not an ancestor of refs/remotes/origin/main"):
            validate_tag(self.root, "v1.2.3-dev")
        side_sha = self.git("rev-parse", "HEAD")
        self.git("update-ref", "refs/remotes/origin/main", side_sha)
        self.assertEqual(validate_tag(self.root, "v1.2.3-dev")["sha"], side_sha)
        self.git("update-ref", "-d", "refs/remotes/origin/main")
        with self.assertRaisesRegex(ValueError, "neither origin/main nor main"):
            validate_tag(self.root, "v1.2.3-dev")
        with self.assertRaisesRegex(ValueError, "does not exist"):
            validate_tag(self.root, "v1.2.3-dev", target_ref="refs/heads/nonexistent")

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
        pack = out / "saodg_rewards.zip"
        metadata = report["reward_datapack"]
        self.assertEqual(metadata, {"name": pack.name, "sha256": hashlib.sha256(pack.read_bytes()).hexdigest(),
                                    "bytes": pack.stat().st_size})
        self.assertEqual(json.loads((out / "verification.json").read_text())["reward_datapack"], metadata)
        with zipfile.ZipFile(pack) as archive:
            self.assertEqual(archive.namelist(), ["pack.mcmeta", "data/saodg/reward_profiles/ruins_01.json"])
            for name in archive.namelist():
                self.assertEqual(archive.read(name), (self.root / "serverpacks/saodg_rewards" / name).read_bytes())
        self.assertEqual(json.loads((out / "verification.json").read_text())["sha256"], report["sha256"])
        self.assertEqual(report['compatibility']['storyFloorAccess']['version'],1)
        self.assertTrue(report['source_dirty'], 'Uncommitted fixture source must not masquerade as an immutable release')
        checksums = (out / "SHA256SUMS.txt").read_text(encoding="utf-8").splitlines()
        self.assertEqual({line.split("  ", 1)[1] for line in checksums},
                         {"saodg-1.2.3-dev.jar", "saodg_rewards.zip", "verification.json"})
        for line in checksums:
            digest, filename = line.split('  ', 1)
            self.assertEqual(hashlib.sha256((out/filename).read_bytes()).hexdigest(), digest)
        with self.assertRaisesRegex(ValueError, "new directory"):
            prepare(self.root, out)

    def test_package_rejects_missing_reward_profile_before_writing(self):
        self.repository()
        self.artifact()
        (self.root / "serverpacks/saodg_rewards/data/saodg/reward_profiles/ruins_01.json").unlink()
        output = self.root / "artifacts"
        with self.assertRaisesRegex(FileNotFoundError, "ruins_01.json"):
            prepare(self.root, output)
        self.assertFalse(output.exists())

    def test_patch_beta_tag_is_validated_as_prerelease(self):
        path = self.root / "gradle.properties"
        path.write_text(path.read_text().replace("1.2.3-dev", "0.5.1beta"), encoding="utf-8")
        self.assertEqual(properties(self.root)["mod_version"], "0.5.1beta")
        self.repository()
        self.git("-c", "tag.gpgSign=false", "tag", "-a", "v0.5.1beta", "-m", "fixture")
        self.assertEqual(validate_tag(self.root, "v0.5.1beta")["prerelease"], "true")

    def test_package_rejects_version_fixtures_and_language_drift_before_writing(self):
        for options, error in [({"version": "0.0.0"}, "version"), ({"fixture": True}, "fixtures"),
                               ({"fallback": '{"changed":"Added"}'}, "language"), ({'missing_story':True}, 'story floor')]:
            with self.subTest(options=options):
                # Rewrite only this fixture's synthetic JAR; no real build output is involved.
                self.artifact(**options)
                with self.assertRaisesRegex(ValueError, error):
                    prepare(self.root, self.root / "artifacts")
                self.assertFalse((self.root / "artifacts").exists())

    def test_package_accepts_translated_en_us_with_matching_keys(self):
        self.repository()
        self.artifact(zh_cn='{"saodg.title":"试炼"}', fallback='{"saodg.title":"Trial"}')
        report = prepare(self.root, self.root / "artifacts")
        self.assertEqual(report["version"], "1.2.3-dev")

    def test_read_only_contract_rejects_tamper_wrong_source_and_unknown_owner(self):
        self.repository();self.artifact();out=self.root/'artifacts';report=prepare(self.root,out)
        jar=next(out.glob('*.jar'));report['source_dirty']=False
        verify(jar,report,report['source_commit'],KNOWN_OWNERS[1])
        with self.assertRaisesRegex(ValueError,'Source commit'):
            verify(jar,report,'0'*40)
        with self.assertRaisesRegex(ValueError,'Pinned artifact'):
            verify(jar,report,expected_digest='0'*64)
        with self.assertRaisesRegex(ValueError,'owner'):
            verify(jar,report,expected_owner='f'*64)
        report['compatibility']['storyFloorAccess']['version']=2
        with self.assertRaisesRegex(ValueError,'manifest'):
            verify(jar,report)
        report=prepare(self.root,self.root/'second')
        with self.assertRaisesRegex(ValueError,'Uncommitted'):
            verify(jar,report)
        report['source_dirty']=False;jar.write_bytes(jar.read_bytes()+b'tamper')
        with self.assertRaisesRegex(ValueError,'digest'):
            verify(jar,report)
