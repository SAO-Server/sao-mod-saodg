"""Stage a role-aware SAODG rollout without writing to source packs or worlds."""
from __future__ import annotations

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))


import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import zipfile

from tools.compat.verify_compat_patches import merge

ROOT = Path(__file__).resolve().parents[2]


def sha(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--development", type=Path, required=True)
    parser.add_argument("--server", type=Path, required=True)
    parser.add_argument("--client", type=Path, required=True)
    parser.add_argument("--artifact", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--jar-only", action="store_true", help="Stage only the verified mod; preserve all pack scripts/configuration")
    args = parser.parse_args()
    roots = {role: path.resolve(strict=True) for role, path in
             [("development", args.development), ("server", args.server), ("client", args.client)]}
    output = args.output.resolve()
    if output.exists() or not output.is_relative_to(ROOT / "build") or any(output.is_relative_to(p) for p in roots.values()):
        raise ValueError("Use a new output directory under this project's build directory")
    artifact = args.artifact.resolve(strict=True)
    verification = json.loads(artifact.with_name("verification.json").read_text())
    if sha(artifact) != verification["sha256"]:
        raise ValueError("Artifact verification digest mismatch")
    if args.jar_only:
        report = {"schema": 1, "scope": "mod_only", "artifact_sha256": sha(artifact), "deployment_performed": False, "roles": {}}
        for role, root in roots.items():
            report["roles"][role] = {"root": str(root), "new_addons": [], "runtime_scripts": [], "runtime_dependencies": [], "scaling": None,
                                     "mods": [{"name": p.name, "sha256": sha(p)} for p in sorted((root / "mods").glob("saodg-*.jar"))]}
        output.mkdir(parents=True)
        for role in ["server", "client"]:
            destination = output / role / "mods" / artifact.name; destination.parent.mkdir(parents=True)
            shutil.copy2(artifact, destination)
        (output / "rollout.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"output": str(output), "scope": "mod_only", "deployed": False})); return
    node = shutil.which("node")
    if not node:
        raise ValueError("Node is required for staged JavaScript syntax checks")
    manifest = json.loads((ROOT / "compat/patches/SOURCE_MANIFEST.json").read_text(encoding="utf-8"))
    scaling = manifest["managed_mob_scaling"]
    prepared = []
    report = {"schema": 1, "created": datetime.now(timezone.utc).isoformat(), "artifact_sha256": sha(artifact),
              "deployment_performed": False, "roles": {}}
    for role, root in roots.items():
        info = {"root": str(root), "profile": "current" if role == "development" else "sao-client-0.8" if role == "client" else "sao-server-0.7",
                "mods": [], "new_addons": [], "blockers": [], "scaling": {}}
        for path in sorted((root / "mods").glob("*.jar")):
            if any(part in path.name.lower() for part in ("saodg", "1cab0b39", "kubejs", "ftb-teams")):
                info["mods"].append({"name": path.name, "sha256": sha(path)})
        for folder in ("kubejs/server_scripts", "kubejs/config"):
            for source in sorted((ROOT / "compat" / folder).glob("sao_dungeon*")):
                relative = source.relative_to(ROOT / "compat"); target = root / relative
                current = sha(target) if target.is_file() else None
                info["new_addons"].append({"file": relative.as_posix(), "before": current, "after": sha(source)})
                if current is not None and current != sha(source):
                    info["blockers"].append("Existing addon differs: " + relative.as_posix())
                prepared.append((output / role / relative, source.read_bytes()))
        job = scaling[info["profile"]]["sources"][0]
        source = root / job["file"]; actual = sha(source)
        info["scaling"] = {"file": job["file"], "actual": actual, "expected": job["sha256"], "patch": job["patch"]}
        if actual == job["sha256"]:
            text = source.read_text(encoding="utf-8").replace("\r\n", "\n")
            changed = merge(job["file"], text, (ROOT / "compat/patches" / job["patch"]).read_text(encoding="utf-8"))
            info["scaling"]["after"] = hashlib.sha256(changed.encode()).hexdigest()
            prepared.append((output / role / job["file"], changed.encode()))
        elif actual == job.get("patched_sha256"):
            info["scaling"]["after"] = actual; info["scaling"]["already_applied"] = True
            prepared.append((output / role / job["file"], source.read_bytes()))
        else:
            info["blockers"].append("Scaling source needs its own exact baseline; do not overwrite from another role")
        runtime = manifest.get("pack_runtime_profiles", {}).get(role)
        info["runtime_scripts"] = []
        if runtime:
            for job in runtime["sources"]:
                path = root / job["file"]; actual = sha(path) if path.is_file() else None
                entry = {"file": job["file"], "before": actual, "after": job["patched_sha256"], "patch": job["patch"]}
                if actual == job["sha256"]:
                    changed = merge(job["file"], path.read_bytes().decode("utf-8").replace("\r\n", "\n"),
                                    (ROOT / "compat/patches" / job["patch"]).read_text(encoding="utf-8")).encode()
                    if hashlib.sha256(changed).hexdigest() != job["patched_sha256"]:
                        raise ValueError("Prepared runtime patch digest mismatch: " + job["file"])
                    prepared.append((output / role / job["file"], changed)); entry["prepared"] = True
                elif actual == job["patched_sha256"]:
                    prepared.append((output / role / job["file"], path.read_bytes())); entry["prepared"] = True; entry["already_applied"] = True
                else:
                    entry["prepared"] = False
                    info["blockers"].append("Runtime source differs; preserve manual changes: " + job["file"])
                info["runtime_scripts"].append(entry)
            info["runtime_limits"] = runtime["limitations"]
        info["runtime_dependencies"] = []
        for job in manifest.get("pack_runtime_dependencies", {}).get(role, []):
            relative = Path(job["file"])
            if relative.is_absolute() or ".." in relative.parts or relative.parent.as_posix() != "kubejs/server_scripts" or relative.suffix != ".js":
                raise ValueError("Unsupported runtime dependency path")
            source = roots[job["source_role"]] / relative
            if not source.is_file() or sha(source) != job["sha256"]:
                raise ValueError("Runtime dependency source differs: " + relative.as_posix())
            target = root / relative
            current = sha(target) if target.is_file() else None
            if current is not None and current != job["sha256"]:
                raise ValueError("Preserve modified runtime dependency: " + relative.as_posix())
            requires = []
            if "required_target" in job:
                required = Path(job["required_target"])
                if required.is_absolute() or ".." in required.parts or required.parent.as_posix() != "kubejs/server_scripts" or required.suffix != ".js":
                    raise ValueError("Unsupported dependency prerequisite path")
                if not (root / required).is_file() or sha(root / required) != job["required_target_sha256"]:
                    raise ValueError("Runtime dependency prerequisite differs: " + required.as_posix())
                requires.append({"file": required.as_posix(), "sha256": job["required_target_sha256"]})
            info["runtime_dependencies"].append({"file": relative.as_posix(), "before": current, "after": job["sha256"],
                                                 "source_role": job["source_role"], "already_applied": current is not None, "requires": requires})
            prepared.append((output / role / relative, source.read_bytes()))
        if role != "development":
            prepared.append((output / role / "mods" / artifact.name, artifact.read_bytes()))
        else:
            info["note"] = "Static server source repository; mod binary is staged only for runtime roles"
        if not runtime:
            info["blockers"].append("Wallet and existing combat guards require role-specific merge before rewards/strict admission")
        info["blockers"].append("Staged script behavior does not prove runtime integration; keep successful rewards disabled until pack validation")
        report["roles"][role] = info
    server_core = next(roots["server"].glob("mods/*1cab0b39*r234*.jar"))
    client_core = next(roots["client"].glob("mods/*1cab0b39*r234*.jar"))
    with zipfile.ZipFile(server_core) as server, zipfile.ZipFile(client_core) as client:
        left, right = set(server.namelist()), set(client.namelist())
        report["core_class_differences"] = {"changed": [n for n in sorted(left & right) if n.endswith(".class") and server.read(n) != client.read(n)],
                                             "server_only": sorted(n for n in left - right if n.endswith(".class")),
                                             "client_only": sorted(n for n in right - left if n.endswith(".class"))}
    output.mkdir(parents=True)
    for target, data in prepared:
        target.parent.mkdir(parents=True, exist_ok=True); target.write_bytes(data)
        if target.suffix == ".js":
            subprocess.run([node, "--check", str(target)], check=True, capture_output=True)
    (output / "rollout.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"output": str(output), "deployed": False,
                      "blockers": {role: info["blockers"] for role, info in report["roles"].items()}}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
