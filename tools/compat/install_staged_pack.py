"""Plan/apply/restore a role-specific staged update; never starts Minecraft or edits a world."""
from __future__ import annotations

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))


import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import uuid

from tools.compat.compat_profile_install import inside, replace, save_receipt


def digest(raw: bytes) -> str:
    return hashlib.sha256(raw).hexdigest()


def allowed(name: str) -> bool:
    parts = Path(name).parts
    return (len(parts) == 3 and parts[:2] in [("kubejs", "server_scripts"), ("kubejs", "config")]
            and Path(name).suffix in [".js", ".json"]) or (len(parts) == 2 and parts[0] == "mods"
                                                        and parts[1].startswith("saodg-") and parts[1].endswith(".jar"))


def prepare(stage: Path, role: str) -> tuple[Path, list[dict]]:
    manifest = json.loads((stage / "rollout.json").read_text(encoding="utf-8"))
    info = manifest["roles"][role]; target = Path(info["root"]).resolve(strict=True)
    jobs = []
    for row in info["new_addons"] + info["runtime_scripts"] + info.get("runtime_dependencies", []):
        jobs.append({"file": row["file"], "before": row["before"], "after": row["after"], "requires": row.get("requires", [])})
    if manifest.get("scope") == "mod_only":
        if jobs or info["scaling"] is not None:
            raise ValueError("Mod-only staging cannot contain script/configuration changes")
    else:
        scaling = info["scaling"]; jobs.append({"file": scaling["file"], "before": scaling["actual"], "after": scaling["after"]})
    jars = list((stage / role / "mods").glob("saodg-*.jar"))
    if len(jars) != 1 or digest(jars[0].read_bytes()) != manifest["artifact_sha256"]:
        raise ValueError("Expected exactly the staged verified SAODG JAR")
    old = [row for row in info["mods"] if row["name"].startswith("saodg-")]
    if len(old) > 1:
        raise ValueError("Multiple installed SAODG versions need review")
    jobs.append({"file": "mods/" + jars[0].name, "before": next((r["sha256"] for r in old if r["name"] == jars[0].name), None), "after": manifest["artifact_sha256"]})
    jobs.extend({"file": "mods/" + row["name"], "before": row["sha256"], "after": None} for row in old if row["name"] != jars[0].name)
    if len({row["file"] for row in jobs}) != len(jobs):
        raise ValueError("Duplicate staged targets")
    prepared = []
    for row in jobs:
        if not allowed(row["file"]):
            raise ValueError("Unsupported update target: " + row["file"])
        path = inside(target, row["file"]); before = path.read_bytes() if path.is_file() else None
        if (digest(before) if before is not None else None) != row["before"]:
            raise ValueError("Target changed after staging; preserve it: " + row["file"])
        after = inside(stage / role, row["file"]).read_bytes() if row["after"] is not None else None
        if (digest(after) if after is not None else None) != row["after"]:
            raise ValueError("Staged content digest mismatch: " + row["file"])
        requirements = row.get("requires", [])
        require_dependencies(target, requirements)
        prepared.append({"file": row["file"], "before": before, "after": after, "requires": requirements})
    return target, prepared


def require_dependencies(target: Path, requirements: list[dict]) -> None:
    for dependency in requirements:
        if not allowed(dependency["file"]):
            raise ValueError("Unsupported runtime prerequisite")
        path = inside(target, dependency["file"])
        if not path.is_file() or digest(path.read_bytes()) != dependency["sha256"]:
            raise ValueError("Runtime prerequisite changed; preserve target: " + dependency["file"])


def apply(target: Path, jobs: list[dict], receipt: Path) -> None:
    if receipt.parent.exists():
        raise ValueError("Use a new backup transaction directory")
    for row in jobs:
        require_dependencies(target, row.get("requires", []))
        path = inside(target, row["file"])
        if (path.read_bytes() if path.is_file() else None) != row["before"]:
            raise ValueError("Concurrent edit before backup: " + row["file"])
    receipt.parent.mkdir(parents=True)
    state = {"schema": 1, "target": str(target.resolve()), "state": "PREPARED", "files": []}
    for index, row in enumerate(jobs):
        if row["before"] is not None:
            replace(receipt.parent / (str(index) + ".original"), row["before"])
        state["files"].append({"file": row["file"], "before": digest(row["before"]) if row["before"] is not None else None,
                               "after": digest(row["after"]) if row["after"] is not None else None,
                               "backup": str(index) + ".original" if row["before"] is not None else None})
    save_receipt(receipt, state)
    for row in jobs:
        require_dependencies(target, row.get("requires", []))
        path = inside(target, row["file"])
        if (path.read_bytes() if path.is_file() else None) != row["before"]:
            raise ValueError("Concurrent edit; transaction retained: " + row["file"])
        if row["after"] is None:
            path.unlink()
        else:
            path.parent.mkdir(parents=True, exist_ok=True); replace(path, row["after"])
    state["state"] = "APPLIED"; save_receipt(receipt, state)


def rollback(receipt: Path) -> None:
    state = json.loads(receipt.read_text(encoding="utf-8")); target = Path(state["target"]).resolve(strict=True)
    if state.get("schema") != 1 or state["state"] not in ["PREPARED", "APPLIED", "ROLLED_BACK"]:
        raise ValueError("Unknown update receipt")
    restores = []
    for row in state["files"]:
        if not allowed(row["file"]):
            raise ValueError("Invalid receipt path")
        path = inside(target, row["file"]); current = path.read_bytes() if path.is_file() else None
        before = inside(receipt.parent, row["backup"]).read_bytes() if row["backup"] else None
        if (digest(before) if before is not None else None) != row["before"]:
            raise ValueError("Corrupt backup; preserve target")
        if (digest(current) if current is not None else None) not in [row["before"], row["after"]]:
            raise ValueError("Manual edit conflicts with rollback: " + row["file"])
        restores.append((path, before, current))
    for path, before, current in restores:
        if (path.read_bytes() if path.is_file() else None) != current:
            raise ValueError("Concurrent edit during rollback")
        if before is None:
            if path.exists(): path.unlink()
        else:
            path.parent.mkdir(parents=True, exist_ok=True); replace(path, before)
    state["state"] = "ROLLED_BACK"; save_receipt(receipt, state)


def require_stopped() -> None:
    result = subprocess.check_output(["powershell", "-NoProfile", "-Command",
                                      "@(Get-Process java,javaw -ErrorAction SilentlyContinue).Count"], text=True).strip()
    if result != "0":
        raise ValueError("Close running Java/Minecraft processes before applying or rolling back")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", type=Path); parser.add_argument("--role", choices=["server", "client"])
    parser.add_argument("--mode", choices=["plan", "apply", "rollback"], default="plan")
    parser.add_argument("--receipt", type=Path); args = parser.parse_args()
    if args.mode == "rollback":
        if not args.receipt: parser.error("rollback needs --receipt")
        require_stopped(); rollback(args.receipt.resolve(strict=True)); print("Original files restored; receipt retained"); return
    if not args.stage or not args.role: parser.error("plan/apply needs --stage and --role")
    stage = args.stage.resolve(strict=True); project = Path(__file__).resolve().parents[2]
    if not stage.is_relative_to(project / "build/integration"):
        raise ValueError("Use a reviewed staging directory under this project")
    target, jobs = prepare(stage, args.role)
    if args.mode == "apply":
        require_stopped(); receipt = target / ".saodg-backups" / uuid.uuid4().hex / "receipt.json"
        apply(target, jobs, receipt); print(json.dumps({"target": str(target), "receipt": str(receipt), "files": len(jobs), "started": False}))
    else:
        print(json.dumps({"target": str(target), "files": [row["file"] for row in jobs], "applied": False}, indent=2))


if __name__ == "__main__": main()
