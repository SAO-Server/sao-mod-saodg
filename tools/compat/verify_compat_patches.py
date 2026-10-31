"""Verify pinned read-only pack sources and syntax-check merged compatibility scripts without installing them."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]
PATCHES = ROOT / "compat" / "patches"


def merge(relative: str, source: str, patch: str) -> str:
    lines = patch.splitlines(keepends=True)
    if lines[:2] != [f"--- a/{relative}\n", f"+++ b/{relative}\n"]:
        raise ValueError(f"unexpected patch target: {relative}")
    original = source.splitlines(keepends=True)
    cursor, index = 0, 2
    result = []
    while index < len(lines):
        header = re.fullmatch(r"@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@[^\n]*\n", lines[index])
        if not header:
            raise ValueError(f"invalid hunk header in {relative}: {lines[index]!r}")
        start = int(header[1]) - 1
        if start < cursor or start > len(original):
            raise ValueError(f"overlapping/outside hunk in {relative}")
        result.extend(original[cursor:start]); cursor = start
        removed, added = 0, 0
        index += 1
        while index < len(lines) and not lines[index].startswith("@@ "):
            line = lines[index]; index += 1
            if line[:1] not in (" ", "+", "-"):
                raise ValueError(f"invalid patch line in {relative}")
            if line[0] in " -":
                if cursor >= len(original) or original[cursor] != line[1:]:
                    raise ValueError(f"patch context mismatch: {relative}:{cursor + 1}")
                cursor += 1; removed += 1
            if line[0] in " +":
                result.append(line[1:]); added += 1
        if removed != int(header[2] or 1) or added != int(header[4] or 1):
            raise ValueError(f"hunk length mismatch in {relative}")
    result.extend(original[cursor:])
    return "".join(result)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pack", type=Path, help="read-only pack with the SOURCE_MANIFEST hashes")
    parser.add_argument("--profile", default="current", choices=["current", "sao-server-0.7"], help="Select the exact source baseline; never fuzz a patch across versions")
    parser.add_argument("--mob-scaling-only", action="store_true", help="Verify only the independently pinned ordinary-mob scaling guard")
    args = parser.parse_args()
    node = shutil.which("node")
    if not node:
        raise RuntimeError("Node.js is required for syntax checks")
    manifest = json.loads((PATCHES / "SOURCE_MANIFEST.json").read_text(encoding="utf-8"))
    if args.mob_scaling_only:
        jobs = manifest["managed_mob_scaling"][args.profile]["sources"]
    elif args.profile == "current":
        material = manifest["material_trade_patches"]
        jobs = list(material["sources"])
        jobs.append({"file": "kubejs/server_scripts/sao_wallet.js", "sha256": material["wallet_source_sha256"], "patch": material["wallet_patch"]})
        history = next(entry for entry in manifest["files"] if entry["file"] == "kubejs/server_scripts/sao_quest_kill_history.js")
        jobs.append({**history, "patch": manifest["legacy_kill_history_patch"]["patch"]})
    else:
        jobs = list(manifest["legacy_server_profiles"][args.profile]["sources"])
    prepared = []
    source_root = args.pack.resolve()
    output = (ROOT / "build" / "compat-validation").resolve()
    if args.profile != "current":
        output /= args.profile
    if args.mob_scaling_only:
        output /= "mob-scaling"
    for job in jobs:
        relative = Path(job["file"])
        if relative.is_absolute() or ".." in relative.parts:
            raise ValueError("source path must stay inside pack and output directories")
        raw = (source_root / relative).read_bytes()
        if hashlib.sha256(raw).hexdigest() != job["sha256"]:
            raise ValueError(f"source hash mismatch; inspect changed pack file: {relative}")
        source = raw.decode("utf-8").replace("\r\n", "\n")
        if not source.endswith("\n"):
            source += "\n"
        prepared.append((output / relative, merge(job["file"], source, (PATCHES / job["patch"]).read_text(encoding="utf-8"))))
    for target, content in prepared:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8", newline="\n")
        subprocess.run([node, "--check", str(target)], check=True, cwd=ROOT)
        print(f"Pinned source + exact patch + syntax OK: {target.relative_to(output)}")
    print("Not installed. Syntax does not prove Rhino mapping, owner authorization, durability or multiplayer behavior.")


if __name__ == "__main__":
    main()
