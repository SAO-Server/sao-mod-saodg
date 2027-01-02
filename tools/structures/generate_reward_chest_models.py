"""Author the five reward cases with custom SAO reward textures, including hinged open variants."""
import json
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/saodg"
TIERS = [
    ("common", 2, 3, 10, "saodg:block/reward/common_body", "saodg:block/reward/common_frame", "saodg:block/reward/common_core"),
    ("fine", 1.5, 2, 11, "saodg:block/reward/fine_body", "saodg:block/reward/fine_frame", "saodg:block/reward/fine_core"),
    ("treasured", 1, 1.5, 12, "saodg:block/reward/treasured_body", "saodg:block/reward/treasured_frame", "saodg:block/reward/treasured_core"),
    ("crimson", .5, 1, 13, "saodg:block/reward/crimson_body", "saodg:block/reward/crimson_frame", "saodg:block/reward/crimson_core"),
    ("azure", 0, .5, 14, "saodg:block/reward/azure_body", "saodg:block/reward/azure_frame", "saodg:block/reward/azure_core"),
]


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def model(rank, config, opened):
    tier, x, z, height, wood, metal, gem = config
    elements = []

    def box(start, end, texture, lid=False):
        element = {"from": start, "to": end,
                   "faces": {face: {"texture": "#" + texture} for face in ("north", "south", "east", "west", "up", "down")}}
        if lid and opened:
            element["rotation"] = {"origin": [8, height - 3, 16 - z], "axis": "x", "angle": 45, "rescale": False}
        elements.append(element)

    # A compact white case, banded green coffer, then progressively taller armored cases.
    box([x, 0, z], [16 - x, 1.5, 16 - z], "metal")
    box([x + .7, 1.5, z + .7], [15.3 - x, height - 3, 15.3 - z], "wood")
    for side in (x, 14.5 - x):
        for end in (z, 14.5 - z):
            box([side, 1.5, end], [side + 1.5, height - 3, end + 1.5], "metal")
    box([x, height - 3, z], [16 - x, height - 1, 16 - z], "metal", True)
    box([x + .5, height - 1, z + .5], [15.5 - x, height, 15.5 - z], "wood", True)
    box([6.5, height - 5, z - .25], [9.5, height - 1.5, z + .75], "gem")
    if rank >= 1:
        for band in (4, 10.5):
            box([band, height, z + .5], [band + 1.5, height + .6, 15.5 - z], "metal", True)
    if rank >= 2:
        # Stepped crown and central crystal distinguish purple from the low green lid.
        box([5, height, 5], [11, height + 1, 11], "metal", True)
        box([6, height + 1, 6], [10, height + 3, 10], "gem", True)
    if rank >= 3:
        # Four battlements and red face plates give the crimson strongbox a fortified silhouette.
        for side in (x, 14 - x):
            for end in (z, 14 - z):
                box([side, height, end], [side + 2, height + 3, end + 2], "metal", True)
        for side in (3, 11):
            box([side, 3, z + .1], [side + 2, height - 4, z + .8], "gem")
    if rank == 4:
        # A higher luminous crown and a second crystal tier cap the azure reliquary.
        box([7, height + 3, 7], [9, height + 5, 9], "gem", True)
        box([1, 2, 4], [2, height - 4, 12], "gem")
        box([14, 2, 4], [15, height - 4, 12], "gem")
    return {"parent": "minecraft:block/block", "textures": {
        "wood": wood, "metal": metal,
        "gem": gem, "particle": metal}, "elements": elements}


def main():
    variants = {}
    for rank, config in enumerate(TIERS):
        tier = config[0]
        name = "reward_chest" + ("" if rank == 0 else "_" + tier)
        for opened in (False, True):
            model_name = name + ("_open" if opened else "")
            write(ASSETS / "models/block" / (model_name + ".json"), model(rank, config, opened))
            for facing, yaw in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
                variants[f"facing={facing},open={str(opened).lower()},tier={tier}"] = {
                    "model": "saodg:block/" + model_name, "y": yaw}
        write(ASSETS / "models/item" / (name + ".json"), {"parent": "saodg:block/" + name})
    write(ASSETS / "blockstates/reward_chest.json", {"variants": variants})


if __name__ == "__main__":
    main()
