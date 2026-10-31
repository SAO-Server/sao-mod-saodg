"""Plan, install or restore exact legacy script patches in a prepared private acceptance copy only."""
from __future__ import annotations

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import uuid
from tools.compat.verify_compat_patches import merge

ROOT = Path(__file__).resolve().parents[2]


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def inside(root: Path, relative: str) -> Path:
    rel = Path(relative)
    if rel.is_absolute() or ".." in rel.parts:
        raise ValueError("Expected a relative path inside the private copy")
    result = (root / rel).resolve()
    if not result.is_relative_to(root.resolve()) or result != (root.resolve() / rel).absolute():
        raise ValueError("Symlink or junction escapes the private copy")
    return result


def replace(path: Path, data: bytes) -> None:
    temporary = path.with_name(path.name + ".saodg-" + uuid.uuid4().hex + ".tmp")
    with temporary.open("xb") as stream:
        stream.write(data)
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(temporary, path)


def save_receipt(path: Path, value: dict) -> None:
    replace(path, (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))


def script_name(relative: str) -> bool:
    parts = Path(relative).parts
    return len(parts) == 3 and parts[:2] == ("kubejs", "server_scripts") and Path(relative).suffix == ".js"


def prepare(target: Path, jobs: list[dict], patches: Path) -> list[dict]:
    prepared = []
    for job in jobs:
        relative = job["file"]
        if not script_name(relative):
            raise ValueError("This installer only handles existing server scripts")
        raw = inside(target, relative).read_bytes()
        if digest(raw) != job["sha256"]:
            raise ValueError("Baseline mismatch; no changes made: " + relative)
        source = raw.decode("utf-8").replace("\r\n", "\n")
        if not source.endswith("\n"):
            source += "\n"
        patch = inside(patches, job["patch"]).read_text(encoding="utf-8")
        after = merge(relative, source, patch).encode("utf-8")
        prepared.append({"file": relative, "before": raw, "after": after})
    if len({item["file"] for item in prepared}) != len(prepared):
        raise ValueError("Duplicate script target")
    return prepared


def install(target: Path, prepared: list[dict], receipt: Path) -> None:
    if receipt.exists() or receipt.parent.exists():
        raise ValueError("A fresh transaction directory is required")
    # Check every input before making any backup or target mutation.
    for item in prepared:
        if inside(target, item["file"]).read_bytes() != item["before"]:
            raise ValueError("Target changed after planning: " + item["file"])
    receipt.parent.mkdir(parents=True)
    state = {"schema": 1, "target": str(target.resolve()), "state": "PREPARED", "files": []}
    for index, item in enumerate(prepared):
        backup = receipt.parent / (str(index) + ".original")
        with backup.open("xb") as stream:
            stream.write(item["before"]); stream.flush(); os.fsync(stream.fileno())
        state["files"].append({"file": item["file"], "before": digest(item["before"]), "after": digest(item["after"]), "backup": backup.name})
    save_receipt(receipt, state)  # Full rollback evidence precedes the first replacement.
    for item in prepared:
        path = inside(target, item["file"])
        if path.read_bytes() != item["before"]:
            raise ValueError("Concurrent edit; transaction retained for rollback: " + item["file"])
        replace(path, item["after"])
    state["state"] = "APPLIED"
    save_receipt(receipt, state)


def rollback(target: Path, receipt: Path) -> None:
    state = json.loads(receipt.read_text(encoding="utf-8"))
    if state.get("schema") != 1 or Path(state["target"]).resolve() != target.resolve() or state.get("state") not in ("PREPARED", "APPLIED", "ROLLED_BACK"):
        raise ValueError("Receipt does not belong to this target or supported transaction")
    restore = []
    seen = set()
    for item in state["files"]:
        if item["file"] in seen or not script_name(item["file"]):
            raise ValueError("Duplicate or unsupported rollback target")
        seen.add(item["file"])
        path = inside(target, item["file"])
        raw = inside(receipt.parent, item["backup"]).read_bytes()
        if digest(raw) != item["before"]:
            raise ValueError("Backup corrupt; originals preserved: " + item["file"])
        if digest(path.read_bytes()) not in (item["before"], item["after"]):
            raise ValueError("Manual edit conflicts with rollback; no files restored: " + item["file"])
        restore.append((path, raw, item["before"], item["after"]))
    for path, raw, before, after in restore:
        if digest(path.read_bytes()) not in (before, after):
            raise ValueError("Concurrent edit; stop and preserve transaction")
        replace(path, raw)
    state["state"] = "ROLLED_BACK"
    save_receipt(receipt, state)


def private_target(path: Path) -> Path:
    target = path.resolve(strict=True)
    if not target.is_relative_to((ROOT / "run").resolve()) or not target.name.startswith("pack-acceptance-"):
        raise ValueError("Only prepared private acceptance copies under this project's run directory are supported")
    manifest = json.loads((target / "acceptance-manifest.json").read_text(encoding="utf-8"))
    if Path(manifest["destination"]).resolve() != target or manifest.get("bind") != "127.0.0.1:25579":
        raise ValueError("Private acceptance manifest mismatch")
    return target


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", type=Path, required=True)
    parser.add_argument("--mode", choices=["plan", "apply", "rollback"], default="plan")
    parser.add_argument("--receipt", help="Rollback receipt, relative to target validation-history")
    parser.add_argument("--scope", choices=["baseline", "mob-scaling"], default="baseline", help="Install the ordinary-mob guard independently of previously installed scripts")
    args = parser.parse_args()
    target = private_target(args.target)
    if args.mode != "plan":
        with socket.socket() as probe:
            probe.settimeout(.5)
            if probe.connect_ex(("127.0.0.1", 25579)) == 0:
                raise ValueError("Stop the private server before changing scripts")
    if args.mode == "rollback":
        if not args.receipt:
            parser.error("rollback requires --receipt")
        receipt = inside(target / "validation-history", args.receipt)
        rollback(target, receipt)
        print("Restored original bytes; receipt retained:", receipt)
        return
    if args.receipt:
        parser.error("--receipt is only used by rollback")
    patches = ROOT / "compat/patches"
    manifest = json.loads((patches / "SOURCE_MANIFEST.json").read_text(encoding="utf-8"))
    jobs = (manifest["managed_mob_scaling"]["sao-server-0.7"]["sources"] if args.scope == "mob-scaling"
            else manifest["legacy_server_profiles"]["sao-server-0.7"]["sources"])
    prepared = prepare(target, jobs, patches)
    node = shutil.which("node")
    if not node:
        raise ValueError("Node is required for merged script syntax checks")
    with tempfile.TemporaryDirectory(prefix="saodg-compat-") as folder:
        for index, item in enumerate(prepared):
            path = Path(folder) / (str(index) + ".js"); path.write_bytes(item["after"])
            subprocess.run([node, "--check", str(path)], check=True, capture_output=True)
            print(item["file"], digest(item["before"]), "->", digest(item["after"]))
    if args.mode == "plan":
        print("Plan only; no files in the private copy were changed. Source baseline is exact; do not force mismatches.")
        return
    receipt = target / "validation-history" / ("compat-install-" + uuid.uuid4().hex) / "receipt.json"
    install(target, prepared, receipt)
    print("Installed scripts only. No worlds, economy, config, EULA or JARs changed. Receipt:", receipt)


if __name__ == "__main__":
    main()
