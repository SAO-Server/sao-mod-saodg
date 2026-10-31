"""Add the pinned missing legacy UI provider to a stopped private acceptance copy."""
from __future__ import annotations

# Support both direct CLI paths and package imports from the repository root.
if __package__ in (None, ""):
    import sys as _sys
    from pathlib import Path as _Path
    _sys.path.insert(0, str(_Path(__file__).resolve().parents[2]))

import argparse
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import uuid
from tools.compat.compat_profile_install import ROOT, digest, inside, private_target, save_receipt

RELATIVE = "kubejs/server_scripts/sao_ui_core.js"


def plan(target: Path) -> tuple[dict, bytes]:
    source = ROOT / "compat/legacy-ui"
    manifest = json.loads((source / "SOURCE.json").read_text(encoding="utf-8"))
    payload = (source / "sao_ui_core.js").read_bytes()
    if digest(payload) != manifest["sha256"]:
        raise ValueError("Pinned provider changed; review its provenance first")
    if digest(inside(target, manifest["dependency"]).read_bytes()) != manifest["dependency_sha256"]:
        raise ValueError("NPC baseline mismatch; this dependency snapshot requires review")
    if inside(target, RELATIVE).exists():
        raise ValueError("Provider already exists; no overwrite is supported")
    for script in inside(target, "kubejs/server_scripts").rglob("*.js"):
        text = script.read_text(encoding="utf-8-sig")
        if "global.saoUI =" in text or "global.saoUI=" in text:
            raise ValueError("An existing UI provider requires manual integration: " + str(script))
    node = shutil.which("node")
    if not node:
        raise ValueError("Node is required for the provider syntax check")
    subprocess.run([node, "--check", str(source / "sao_ui_core.js")], check=True, capture_output=True)
    return manifest, payload


def apply(target: Path, manifest: dict, payload: bytes) -> Path:
    # Recheck immediately before mutation. Existing scripts are never replaced.
    current, checked = plan(target)
    if current != manifest or checked != payload:
        raise ValueError("Source changed after planning")
    receipt = target / "validation-history" / ("legacy-ui-" + uuid.uuid4().hex) / "receipt.json"
    receipt.parent.mkdir(parents=True, exist_ok=False)
    state = {"schema": 1, "kind": "legacy_ui_dependency", "target": str(target),
             "file": RELATIVE, "before": None, "after": digest(payload), "source": manifest, "state": "PREPARED"}
    save_receipt(receipt, state)
    with inside(target, RELATIVE).open("xb") as output:
        output.write(payload); output.flush(); os.fsync(output.fileno())
    state["state"] = "APPLIED"; save_receipt(receipt, state)
    return receipt


def rollback(target: Path, receipt: Path) -> None:
    state = json.loads(receipt.read_text(encoding="utf-8"))
    if (state.get("schema") != 1 or state.get("kind") != "legacy_ui_dependency" or state.get("target") != str(target)
            or state.get("file") != RELATIVE or state.get("before") is not None
            or state.get("state") not in ("PREPARED", "APPLIED", "ROLLED_BACK")):
        raise ValueError("Unexpected receipt; no file changed")
    path = inside(target, RELATIVE)
    if path.exists():
        if digest(path.read_bytes()) != state["after"]:
            raise ValueError("Manual edit or incomplete write; preserve the file and review it before rollback")
        path.unlink()  # Only this exact added file; never recursive.
    state["state"] = "ROLLED_BACK"; save_receipt(receipt, state)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", type=Path, required=True)
    parser.add_argument("--mode", choices=["plan", "apply", "rollback"], default="plan")
    parser.add_argument("--receipt", help="Receipt relative to target validation-history")
    args = parser.parse_args()
    target = private_target(args.target)
    if args.mode != "plan":
        with socket.socket() as probe:
            probe.settimeout(.5)
            if probe.connect_ex(("127.0.0.1", 25579)) == 0:
                raise ValueError("Stop the private server before modifying scripts")
    if args.mode == "rollback":
        if not args.receipt:
            parser.error("rollback requires --receipt")
        rollback(target, inside(target / "validation-history", args.receipt))
        print("ROLLED_BACK; receipt retained")
        return
    if args.receipt:
        parser.error("--receipt is only used for rollback")
    manifest, payload = plan(target)
    print(RELATIVE, "ABSENT ->", digest(payload))
    if args.mode == "plan":
        print("Plan only; no target files changed")
    else:
        print("APPLIED; receipt:", apply(target, manifest, payload))


if __name__ == "__main__":
    main()
