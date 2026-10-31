"""Read-only room/template reference audit; inactive functional rooms stay protected."""
from __future__ import annotations

import argparse
import json
from pathlib import Path, PurePosixPath
import re

ROOT = Path(__file__).resolve().parents[2]


def audit(root):
    data = root / "src/main/resources/data/saodg"
    active = set()
    errors = []
    for path in (data / "dungeons").glob("*.json"):
        pool = json.loads(path.read_text(encoding="utf-8-sig"))["layout"]["room_pool"]
        if len(pool) != len(set(pool)):
            errors.append(f"Duplicate room ID in {path.name}")
        active.update(pool)
    rooms = {"saodg:" + p.relative_to(data / "rooms").with_suffix("").as_posix(): p
             for p in (data / "rooms").rglob("*.json")}
    errors.extend(f"Missing active room {rid}" for rid in sorted(active - rooms.keys()))
    referenced = set()
    def collect(value):
        if isinstance(value, dict):
            for key, item in value.items():
                if key in {"template", "body_template", "wall_template"}:
                    namespace, name = item.split(":", 1)
                    if namespace == "saodg":
                        if PurePosixPath(name).is_absolute() or ".." in PurePosixPath(name).parts:
                            errors.append(f"Unsafe template ID {item}")
                        else:
                            referenced.add("structures/" + name + ".nbt")
                else:
                    collect(item)
        elif isinstance(value, list):
            for item in value:
                collect(item)
    for path in rooms.values():
        collect(json.loads(path.read_text(encoding="utf-8-sig")))
    for path in (root / "src/main/java").rglob("*.java"):
        source = path.read_text(encoding="utf-8-sig")
        referenced.update("structures/" + name + ".nbt" for name in re.findall(
            r'new ResourceLocation\(\s*(?:"saodg"|Saodg\.MOD_ID)\s*,\s*"structures/([^"\n]+)\.nbt"', source))
    existing = {p.relative_to(data).as_posix() for p in (data / "structures").rglob("*.nbt")
                if "beta" not in p.relative_to(data / "structures").parts}
    errors.extend(f"Missing template {name}" for name in sorted(referenced - existing))
    errors.extend(f"Unreferenced production template {name}" for name in sorted(existing - referenced))
    return {"active_rooms": len(active), "inactive_protected_rooms": sorted(rooms.keys() - active),
            "production_templates": len(existing), "referenced_templates": len(referenced),
            "errors": errors}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    report = audit(ROOT)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    if args.check and (report["errors"] or not report["active_rooms"]):
        parser.exit(1, "Content reference audit failed\n")


if __name__ == "__main__":
    main()
