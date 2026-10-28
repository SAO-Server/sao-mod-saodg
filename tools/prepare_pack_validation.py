"""Prepare an isolated local copy of a pack for acceptance; never starts or accepts its EULA."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import shutil
import tomllib
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest()


def metadata(path: Path) -> dict:
    with zipfile.ZipFile(path) as archive:
        if "META-INF/mods.toml" not in archive.namelist():
            return {"mods": [], "dependencies": {}, "note": "no Forge metadata"}
        source = tomllib.loads(archive.read("META-INF/mods.toml").decode("utf-8"))
        return {"mods": [{"id": mod.get("modId"), "version": mod.get("version")} for mod in source.get("mods", [])],
                "dependencies": source.get("dependencies", {})}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server-source", type=Path, required=True)
    parser.add_argument("--mod-jar", type=Path, required=True)
    args = parser.parse_args()
    source = args.server_source.resolve(strict=True)
    artifact = args.mod_jar.resolve(strict=True)
    if not any(mod["id"] == "saodg" for mod in metadata(artifact)["mods"]):
        raise SystemExit("The supplied artifact must declare the SAODG mod")
    forge_args = Path("libraries/net/minecraftforge/forge/1.20.1-47.4.10/win_args.txt")
    if not (source / forge_args).is_file() or not (source / "mods").is_dir():
        raise SystemExit("Expected the pinned Forge 47.4.10 server distribution")
    allowed = ("mods", "libraries", "config", "defaultconfigs", "kubejs", "tacz", "tlm_custom_pack", "simukraftbuilding")
    files = []
    for name in allowed:
        directory = source / name
        if not directory.exists():
            continue
        for path in directory.rglob("*"):
            if path.is_symlink() or getattr(path, "is_junction", lambda: False)() or not path.resolve().is_relative_to(source):
                raise SystemExit(f"Source link leaves the reviewed distribution: {path.relative_to(source)}")
            if path.is_file():
                files.append(path)
    original_mods = []
    for path in sorted((source / "mods").glob("*.jar")):
        value = metadata(path)
        if any(mod["id"] == "saodg" for mod in value["mods"]):
            raise SystemExit("Source already contains SAODG; choose a reviewed baseline explicitly")
        original_mods.append({"file": path.name, "sha256": sha256(path), **value})
    identity = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:8]
    destination = ROOT / "run" / ("pack-acceptance-" + identity)
    destination.mkdir(parents=True, exist_ok=False)
    print(f"Private pack: {destination}\nCopying {len(files)} reviewed-path files; source remains read-only", flush=True)
    hashes = []
    for path in files:
        relative = path.relative_to(source)
        target = destination / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        before = sha256(path)
        shutil.copy2(path, target)
        if sha256(target) != before or sha256(path) != before:
            raise SystemExit(f"Copy/source changed during snapshot: {relative}")
        hashes.append({"path": relative.as_posix(), "sha256": before, "size": target.stat().st_size})
    target = destination / "mods" / artifact.name
    if target.exists():
        raise SystemExit("Never overwrite a copied pack mod")
    shutil.copy2(artifact, target)
    if sha256(artifact) != sha256(target):
        raise SystemExit("SAODG artifact copy differs")
    (destination / "eula.txt").write_text("# Requires the user's separate acceptance before startup.\neula=false\n", encoding="utf-8")
    (destination / "server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25579\nenable-rcon=false\nenable-query=false\nonline-mode=false\n"
        "level-name=acceptance_world\ngamemode=creative\ndifficulty=normal\nmax-players=4\n"
        "view-distance=3\nsimulation-distance=3\nspawn-protection=0\nenable-command-block=false\n", encoding="utf-8")
    config = destination / "defaultconfigs/saodg-server.toml"
    if config.exists():
        raise SystemExit("Unexpected existing SAODG config; preserve and review before use")
    config.parent.mkdir(parents=True, exist_ok=True)
    config.write_text('[dungeon]\nenableDevelopmentRuns=false\nenableDevelopmentRewards=false\npreset="SAO_SERVER"\n', encoding="utf-8")
    report = {"source": str(source), "destination": str(destination), "status": "prepared_not_started_eula_pending",
              "bind": "127.0.0.1:25579", "source_root_eula": (source / "eula.txt").read_text(encoding="utf-8") if (source / "eula.txt").is_file() else None,
              "artifact": {"source": str(artifact), "sha256": sha256(target)}, "mods": original_mods, "copied_files": hashes,
              "not_copied": ["worlds", "playerdata", "ops.json", "whitelists", "original server.properties", "original JVM startup scripts"]}
    (destination / "acceptance-manifest.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (destination / "ACCEPTANCE_README.txt").write_text(
        "Prepared only. EULA remains false; no server started.\n"
        "After explicit user acceptance, run Java 17 from THIS directory with:\n"
        f'java -Xms1G -Xmx4G @{forge_args.as_posix()} nogui\n'
        "Keep admission and rewards disabled for the initial compatibility audit.\n", encoding="utf-8")
    print(f"Prepared {len(original_mods)} baseline JARs + SAODG; EULA=false; manifest: {destination / 'acceptance-manifest.json'}", flush=True)


if __name__ == "__main__":
    main()
