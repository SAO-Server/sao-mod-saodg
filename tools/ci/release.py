"""Validate immutable release refs and prepare the NeoForge JAR and reward datapack."""
from __future__ import annotations

import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))
from tools.compat.story_access_manifest import inspect_bridge
VERSION = re.compile(r"(?:[0-9]+\.[0-9]+(?:\.[0-9]+)?(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?(?:\+[0-9A-Za-z.-]+)?|[0-9]+\.[0-9]+(?:\.[0-9]+)?beta)\Z")
REWARD_PACK = "saodg_rewards"
REWARD_PACK_ENTRIES = ("pack.mcmeta", "data/saodg/reward_profiles/ruins_01.json")
DEFAULT_RELEASE_REFS = ("refs/remotes/origin/main", "refs/heads/main")


def is_prerelease(version):
    return "-" in version.split("+", 1)[0] or version.endswith("beta")


def properties(root):
    values = {}
    for line in (root / "gradle.properties").read_text(encoding="utf-8-sig").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            if key.strip() in values:
                raise ValueError(f"Duplicate property {key.strip()}")
            values[key.strip()] = value.strip()
    if not VERSION.fullmatch(values["mod_version"]) or not re.fullmatch(r"[a-z][a-z0-9_]*", values["mod_id"]):
        raise ValueError("Invalid mod version or ID")
    return values


def resolve_release_branch(root, target_ref=None):
    def rev_exists(ref):
        result = subprocess.run(
            ["git", "rev-parse", "--verify", "--quiet", f"{ref}^{{commit}}"],
            cwd=root, text=True, capture_output=True,
        )
        return result.returncode == 0

    if target_ref is not None:
        if not rev_exists(target_ref):
            raise ValueError(f"Release target ref {target_ref!r} does not exist")
        return target_ref
    for candidate in DEFAULT_RELEASE_REFS:
        if rev_exists(candidate):
            return candidate
    raise ValueError("Cannot verify release ancestry: neither origin/main nor main ref exists")


def validate_tag(root, tag, target_ref=None):
    version = properties(root)["mod_version"]
    if tag != f"v{version}":
        raise ValueError(f"Tag {tag!r} must equal v{version}; never override mod_version from a tag")
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=root, text=True).strip()
    if git("cat-file", "-t", f"refs/tags/{tag}") != "tag":
        raise ValueError("Release tag must be annotated")
    sha = git("rev-parse", f"refs/tags/{tag}^{{commit}}")
    if sha != git("rev-parse", "HEAD"):
        raise ValueError("Checkout does not match the release tag")
    release_ref = resolve_release_branch(root, target_ref)
    ancestry = subprocess.run(
        ["git", "merge-base", "--is-ancestor", sha, release_ref],
        cwd=root, text=True, capture_output=True,
    )
    if ancestry.returncode != 0:
        raise ValueError(
            f"Release tag {tag!r} ({sha[:12]}) is not an ancestor of {release_ref}; "
            "merge into main before tagging a release"
        )
    return {"tag": tag, "version": version, "sha": sha,
            "prerelease": "true" if is_prerelease(version) else "false"}


def release_notes(root, version):
    lines = (root / "CHANGELOG.md").read_text(encoding="utf-8-sig").splitlines()
    start = next((i + 1 for i, line in enumerate(lines)
                  if re.match(r"^##\s+" + re.escape(version) + r"(?:\s|$)", line)), None)
    if start is None:
        raise ValueError(f"Missing CHANGELOG section for {version}")
    end = next((i for i in range(start, len(lines)) if lines[i].startswith("## ")), len(lines))
    notes = "\n".join(lines[start:end]).strip()
    if not notes:
        raise ValueError("Empty release notes")
    return notes + "\n\nCI 构建与隔离测试不代表真人联机、完整整合包或正式经济验收通过。\n"


def junit_summary(root, build_dir=None):
    build_dir = Path(build_dir) if build_dir is not None else root / "build"
    suites = list((build_dir / "test-results/test").glob("TEST-*.xml"))
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    skipped = []
    for path in suites:
        suite = ET.parse(path).getroot()
        for key in totals:
            totals[key] += int(suite.get(key, "0"))
        skipped.extend(f"{suite.get('name')}.{case.get('name')}"
                       for case in suite.findall("testcase") if case.find("skipped") is not None)
    if not suites or totals["failures"] or totals["errors"] or totals["tests"] <= totals["skipped"]:
        raise ValueError("Missing, failed or entirely skipped JUnit results")
    return {**totals, "skipped_cases": skipped}


def reward_datapack(root):
    directory = root / "serverpacks" / REWARD_PACK
    data = BytesIO()
    with zipfile.ZipFile(data, "w") as archive:
        for name in REWARD_PACK_ENTRIES:
            archive.writestr(zipfile.ZipInfo(name), (directory / name).read_bytes(),
                             compress_type=zipfile.ZIP_DEFLATED)
    return data.getvalue()


def prepare(root, output, build_dir=None):
    output = output.resolve()
    if output.exists():
        raise ValueError("Artifact output must be a new directory")
    props = properties(root)
    version, mod_id = props["mod_version"], props["mod_id"]
    build_dir = Path(build_dir) if build_dir is not None else root / "build"
    jar = build_dir / "libs" / f"{mod_id}-{version}.jar"
    if not jar.is_file():
        raise ValueError("Primary NeoForge JAR is missing; a pack-acceptance JAR is not a release artifact")
    notes = release_notes(root, version)
    junit = junit_summary(root, build_dir)
    with zipfile.ZipFile(jar) as archive:
        compatibility = inspect_bridge(archive)
        names = set(archive.namelist())
        if any(n.startswith(("cn/saodg/packtest/", "references/", "run/", "logs/"))
               or n.endswith("GameTest.class") or "/structures/beta/" in n for n in names):
            raise ValueError("Development fixtures or authoring experiments entered the JAR")
        if f'version="{version}"' not in archive.read("META-INF/mods.toml").decode():
            raise ValueError("Packaged version differs from gradle.properties")
        configs = ("saodg.mixins.json", "saodg.sao.mixins.json", "saodg.tacz.mixins.json",
                   "saodg.ftb.mixins.json", "saodg.pfm.mixins.json", "saodg.refmap.json")
        if not set(configs) <= names:
            raise ValueError("Missing runtime Mixin configuration/refmap")
        zh_cn = json.loads(archive.read("assets/saodg/lang/zh_cn.json").decode("utf-8"))
        en_us = json.loads(archive.read("assets/saodg/lang/en_us.json").decode("utf-8"))
        if (not isinstance(zh_cn, dict) or not isinstance(en_us, dict)
                or set(zh_cn) != set(en_us)
                or not all(isinstance(v, str) for v in en_us.values())):
            raise ValueError("Default language keys differ from the Chinese source")
        expected = {p.relative_to(root / "src/main/resources").as_posix()
                    for p in (root / "src/main/resources/data/saodg/structures").rglob("*.nbt")
                    if "beta" not in p.relative_to(root / "src/main/resources/data/saodg/structures").parts}
        actual = {n for n in names if n.startswith("data/saodg/structures/") and n.endswith(".nbt")}
        if actual != expected:
            raise ValueError("Packaged production templates differ from source")
    sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
    source_dirty = bool(subprocess.check_output(["git", "-c", "core.fileMode=false", "status", "--porcelain", "--untracked-files=normal"], cwd=root, text=True).strip())
    digest = hashlib.sha256(jar.read_bytes()).hexdigest()
    pack = reward_datapack(root)
    pack_name = f"{REWARD_PACK}.zip"
    pack_digest = hashlib.sha256(pack).hexdigest()
    report = {"version": version, "source_commit": sha, "source_dirty": source_dirty,
              "compatibility": compatibility, "minecraft": props["minecraft_version"],
              "neoforge": props["neoforge_version"], "sha256": digest, "bytes": jar.stat().st_size,
              "reward_datapack": {"name": pack_name, "sha256": pack_digest, "bytes": len(pack)},
              "templates": len(actual), "junit": junit, "runtime_tests": "separate CI jobs",
              "release_status": "development_only" if is_prerelease(version) else "not_production_acceptance"}
    output.mkdir(parents=True, exist_ok=False)
    shutil.copyfile(jar, output / jar.name)
    (output / pack_name).write_bytes(pack)
    verification = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    (output / "verification.json").write_bytes(verification.encode('utf-8'))
    verification_digest = hashlib.sha256(verification.encode('utf-8')).hexdigest()
    checksums = f"{digest}  {jar.name}\n{verification_digest}  verification.json\n{pack_digest}  {pack_name}\n"
    (output / "SHA256SUMS.txt").write_bytes(checksums.encode("utf-8"))
    (output / "RELEASE_NOTES.md").write_text(notes, encoding="utf-8")
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    validate = sub.add_parser("validate-tag")
    validate.add_argument("--tag", required=True)
    validate.add_argument("--github-output", type=Path)
    validate.add_argument("--target-ref", help="Release branch ref that must contain the tagged commit (default: origin/main or main)")
    package = sub.add_parser("prepare")
    package.add_argument("--output", type=Path, default=ROOT / "build/ci-artifacts")
    package.add_argument("--build-dir", type=Path, help="Read an explicitly isolated local Gradle output instead of build/")
    args = parser.parse_args()
    try:
        result = validate_tag(ROOT, args.tag, args.target_ref) if args.command == "validate-tag" else prepare(ROOT, args.output, args.build_dir)
        if args.command == "validate-tag" and args.github_output:
            with args.github_output.open("a", encoding="utf-8") as stream:
                stream.writelines(f"{key}={value}\n" for key, value in result.items())
        print(json.dumps(result, ensure_ascii=False))
    except (ValueError, KeyError, OSError, subprocess.CalledProcessError, zipfile.BadZipFile) as error:
        parser.exit(2, f"error: {error}\n")


if __name__ == "__main__":
    main()
