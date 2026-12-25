"""Create an isolated 32-cell GameTest datapack without modifying production rooms."""
import json
from pathlib import Path
from shutil import copyfile

ROOT = Path(__file__).resolve().parents[2]
TEST = ROOT / "src/gameTest/resources/data/saodg"
OUTPUT = ROOT / "build/compact-pack-runtime/world/datapacks/compact_fixture"


def write(path, data):
    path.parent.mkdir(exist_ok=True, parents=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")


def main():
    data = OUTPUT / "data/saodg"
    dungeon = json.loads((ROOT / "src/main/resources/data/saodg/dungeons/ruins_01.json").read_text(encoding="utf-8"))
    trial = dungeon["difficulties"]["trial"]
    trial["sequence"] = ["entrance", "combat", "combat", "combat", "combat", "elite", "outpost", "boss"]
    dungeon["difficulties"] = {"trial": trial}
    dungeon["content_version"] = "compact-test"
    layout = dungeon["layout"]
    layout.update(cell_size=32, room_pool=[])
    source = json.loads((TEST / "compact_test.json").read_text(encoding="utf-8"))
    for kind in dict.fromkeys(trial["sequence"]):
        layout["room_pool"].append("saodg:compact_fixture/" + kind)
        room = dict(source, type=kind, size=[32, 10, 32], footprint=[1, 1],
                    parts=[{"template": "saodg:compact_fixture/tile", "offset": [0, 0, 0]}])
        room["ports"] = [dict(p) for p in source["ports"] if p["min"][0] < 32]
        room["ports"].append(dict(id="east", facing="east", min=[31, 2, 13], max=[31, 6, 18]))
        if kind != "entrance":
            room.update(enemies=1, spawns=[[8, 2, 8]])
        if kind in ("elite", "boss"):
            depth = 2 if kind == "boss" else 1
            room.update(footprint=[2, depth], size=[64, 10, 32 * depth],
                        parts=[dict(template="saodg:compact_fixture/tile", offset=[x, 0, z])
                               for x in (0, 32) for z in range(0, depth * 32, 32)])
            room["ports"] = [dict(p) for p in source["ports"]]
            if depth == 2:
                for port in room["ports"]:
                    if port["facing"] == "south":
                        for key in ("min", "max"):
                            port[key] = [*port[key][:2], 63]
                for direction, x in (("east", 63), ("west", 0)):
                    room["ports"].append(dict(id=direction + "2", facing=direction, min=[x, 2, 45], max=[x, 6, 50]))
        if kind == "boss":
            room.update(boss="saodg:ruin_sentinel", boss_seals=[[9, 2, 9], [22, 2, 22]])
        elif kind != "entrance":
            room["encounter"] = "saodg:ruins/" + ("combat_light" if kind == "combat" else kind)
        write(data / "rooms/compact_fixture" / (kind + ".json"), room)
    write(data / "dungeons/compact_fixture.json", dungeon)
    write(OUTPUT / "pack.mcmeta", {"pack": {"pack_format": 15, "description": "SAODG compact geometry test only"}})
    destination = data / "structures/compact_fixture/tile.nbt"
    destination.parent.mkdir(parents=True, exist_ok=True)
    copyfile(TEST / "structures/compact_test/tile.nbt", destination)
    print(OUTPUT)


if __name__ == "__main__":
    main()
