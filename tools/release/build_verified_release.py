"""Build a traceable development JAR from committed sources in a fresh private export."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import stat
import subprocess
import uuid
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def git(*arguments: str) -> str:
    return subprocess.check_output(["git", *arguments], cwd=ROOT, text=True, encoding="utf-8").strip()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, required=True)
    parser.add_argument("--package-only", action="store_true", help="Compile and reobfuscate the committed runtime only; explicitly report that JUnit and runtime tests were not run")
    args = parser.parse_args()
    java_home = args.java_home.resolve(strict=True)
    if not (java_home / "bin/java.exe").is_file():
        raise SystemExit("A Windows JDK 17 home is required")
    if git("status", "--porcelain", "--untracked-files=no"):
        raise SystemExit("Commit tracked changes first; the export must represent the current source exactly")
    commit = git("rev-parse", "HEAD")
    stamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:8]
    export = ROOT / ".gradle" / f"source-release-{commit[:12]}-{stamp}"
    export.mkdir(parents=True, exist_ok=False)
    archive = export.with_suffix(".zip")
    subprocess.run(["git", "archive", "--format=zip", f"--output={archive}", commit], cwd=ROOT, check=True)
    with zipfile.ZipFile(archive) as source:
        for entry in source.infolist():
            name = PurePosixPath(entry.filename)
            mode = entry.external_attr >> 16
            if name.is_absolute() or ".." in name.parts or ":" in entry.filename or "\\" in entry.filename or stat.S_ISLNK(mode):
                raise SystemExit(f"Unsafe archive path/type retained for inspection: {entry.filename}")
            if not (export / entry.filename).resolve().is_relative_to(export.resolve()):
                raise SystemExit("Archive entry escapes its fresh source export")
        source.extractall(export)
    properties = dict(line.strip().split("=", 1) for line in (export / "gradle.properties").read_text(encoding="utf-8").splitlines()
                      if "=" in line and not line.lstrip().startswith("#"))
    version = properties["mod_version"]
    if not version.replace(".", "").replace("-", "").replace("_", "").isalnum():
        raise SystemExit("Unsafe version filename")
    destination = ROOT / "build" / "verified" / f"{version}-{commit[:12]}-{stamp}"
    destination.mkdir(parents=True, exist_ok=False)
    environment = os.environ.copy()
    environment["JAVA_HOME"] = str(java_home)
    environment["GRADLE_USER_HOME"] = str(ROOT / ".gradle/user-home")
    environment["TEMP"] = environment["TMP"] = str(ROOT / ".gradle/tmp")
    Path(environment["TEMP"]).mkdir(parents=True, exist_ok=True)
    log = destination / "build.log"
    print(f"Committed source: {commit}\nPrivate export: {export}\nBuild log: {log}", flush=True)
    tasks = ["jar"] if args.package_only else ["build"]
    command = ["cmd.exe", "/d", "/c", str(export / "gradlew.bat"), *tasks, "--offline", "--console=plain"]
    with log.open("w", encoding="utf-8") as output:
        result = subprocess.run(command, cwd=export, env=environment, stdout=output, stderr=subprocess.STDOUT, check=False)
    if result.returncode != 0:
        raise SystemExit(f"Build failed; original sources and all evidence retained: {log}")
    candidate = export / "build/libs" / f"{properties['mod_id']}-{version}.jar"
    if not candidate.is_file():
        raise SystemExit("Expected reobfuscated JAR was not produced")
    tracked = set(git("ls-tree", "-r", "--name-only", commit, "src/main/resources").splitlines())
    expected_structures = {path.removeprefix("src/main/resources/") for path in tracked if path.endswith(".nbt")}
    with zipfile.ZipFile(candidate) as jar:
        entries = set(jar.namelist())
        structures = {path for path in entries if path.startswith("data/saodg/structures/") and path.endswith(".nbt")}
        if structures != expected_structures or any("/beta/" in path for path in structures):
            raise SystemExit("Packaged structures differ from registered committed content; retained for inspection")
        if any(path.startswith(("references/", "run/", "logs/", "src/gameTest/", "cn/saodg/packtest/")) or path.endswith(".dat") for path in entries):
            raise SystemExit("Development/world content entered the JAR")
        for name in ("saodg.mixins.json", "saodg.tacz.mixins.json", "saodg.ftb.mixins.json", "saodg.pfm.mixins.json", "saodg.refmap.json"):
            if name not in entries:
                raise SystemExit(f"Missing required runtime mapping/config: {name}")
        languages = [json.loads(jar.read(f"assets/saodg/lang/{locale}.json")) for locale in ("zh_cn", "en_us")]
        if not isinstance(languages[0], dict) or not isinstance(languages[1], dict) or set(languages[0]) != set(languages[1]):
            raise SystemExit("Default localization keys differ from canonical localization")
        if f'version="{version}"' not in jar.read("META-INF/mods.toml").decode("utf-8"):
            raise SystemExit("Packaged mod version differs from the exported source")
    tests = None
    if not args.package_only:
        suites = [ET.parse(path).getroot() for path in (export / "build/test-results/test").glob("TEST-*.xml")]
        tests = sum(int(suite.attrib["tests"]) for suite in suites)
        if not suites or any(int(suite.attrib["failures"]) or int(suite.attrib["errors"]) or int(suite.attrib["skipped"]) for suite in suites):
            raise SystemExit("JUnit results are missing, failed or skipped")
    artifact = destination / candidate.name
    payload = candidate.read_bytes()
    with artifact.open("xb") as output:
        output.write(payload)
    digest = hashlib.sha256(payload).hexdigest()
    (destination / "SHA256SUMS.txt").write_text(f"{digest}  {artifact.name}\n", encoding="utf-8")
    report = {"source_commit": commit, "source_archive_sha256": hashlib.sha256(archive.read_bytes()).hexdigest(),
              "version": version, "neoforge": properties["neoforge_version"], "minecraft": properties["minecraft_version"],
              "artifact": str(artifact), "sha256": digest, "size": len(payload), "junit_passed": tests,
              "junit_executed_by_this_tool": not args.package_only, "validation_scope": "packaging_only" if args.package_only else "build_and_junit",
              "structure_count": len(structures), "localization_keys": len(languages[0]), "source_export": str(export),
              "build_log": str(log), "game_test_executed_by_this_tool": False, "release_status": "development_only"}
    (destination / "verification.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    test_summary = "NOT RUN (packaging only)" if args.package_only else str(tests)
    print(f"PASS: {artifact}\nSHA256: {digest}\nJUnit: {test_summary}; structures: {len(structures)}; development only", flush=True)


if __name__ == "__main__":
    main()
