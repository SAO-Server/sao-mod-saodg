"""Read-only room/template reference audit; inactive functional rooms stay protected."""
from __future__ import annotations

import argparse
import json
from pathlib import Path, PurePosixPath
import re

ROOT = Path(__file__).resolve().parents[2]


def check_geometry(room, cell_size):
    """Validate author coordinates before packaging. Runtime also checks NBT volumes."""
    w, d = room["footprint"]
    x, h, z = room["size"]
    if cell_size not in (32, 48) or (x, z) != (w * cell_size, d * cell_size):
        raise ValueError("size does not match layout.cell_size and footprint")
    cells = {tuple(c) for c in room.get("cells", [(i, j) for i in range(w) for j in range(d)])}
    y = room.get("door_y", 2)
    for port in room["ports"]:
        dx, dz = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[port["facing"]]
        i, j = port["min"][0] // cell_size, port["min"][2] // cell_size
        if (i, j) not in cells or (i + dx, j + dz) in cells:
            raise ValueError("port not on exterior cell")
        start = cell_size // 2 - 3
        left = i * cell_size + (start if not dx else cell_size - 1 if dx > 0 else 0)
        front = j * cell_size + (start if not dz else cell_size - 1 if dz > 0 else 0)
        if (port["min"] != [left, y, front] or
                port["max"] != [left + 5 * abs(dz), y + 4, front + 5 * abs(dx)]):
            raise ValueError("expected centered 6x5 port at door_y")
    return cell_size + 1


def audit(root):
    data = root / "src/main/resources/data/saodg"
    active = set()
    sizes = {}
    errors = []
    for path in (data / "dungeons").glob("*.json"):
        layout = json.loads(path.read_text(encoding="utf-8-sig"))["layout"]
        pool = layout["room_pool"]
        size = layout.get("cell_size", 48)
        if type(size) is not int or size not in (32, 48):
            errors.append(f"Invalid cell_size in {path.name}")
            continue
        for rid in pool:
            if sizes.setdefault(rid, size) != size:
                errors.append(f"Mixed cell sizes for {rid}")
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
    for rid, path in rooms.items():
        room = json.loads(path.read_text(encoding="utf-8-sig"))
        if rid in sizes:
            try:
                check_geometry(room, sizes[rid])
            except (KeyError, ValueError, TypeError, IndexError) as exc:
                errors.append(f"{rid}: {exc}")
        collect(room)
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
    parser.add_argument("--room", type=Path)
    parser.add_argument("--cell-size", type=int, choices=(32, 48), default=48)
    args = parser.parse_args()
    if args.room:
        stride = check_geometry(json.loads(args.room.read_text(encoding="utf-8-sig")), args.cell_size)
        print(json.dumps({"cell_size": args.cell_size, "stride": stride}))
        return
    report = audit(ROOT)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    if args.check and (report["errors"] or not report["active_rooms"]):
        parser.exit(1, "Content reference audit failed\n")


if __name__ == "__main__":
    main()
