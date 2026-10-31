"""Export historical prototype fixtures locally; never overwrite active mod content."""
import gzip
import json
import pathlib
import struct

# The simple combat prototypes were retired from production in 0.41.64-dev.
# Keep this historical generator useful without recreating retired rooms or
# replacing the current fixed-room pool when someone runs it for reference.
ROOT = pathlib.Path(__file__).resolve().parents[2] / "build/legacy_room_fixtures/data/saodg"


def integer(value):
    return struct.pack(">i", value)


def string(value):
    encoded = value.encode("utf-8")
    return struct.pack(">H", len(encoded)) + encoded


def tag(kind, name, payload):
    return bytes([kind]) + string(name) + payload


def secret_spec(variant, kind):
    if kind not in ("combat", "elite", "puzzle"):
        return None
    pattern = (variant - 1) % 4
    quadrant = 2 + variant % 2 if kind == "puzzle" else pattern
    x, z = [(10, 10), (37, 10), (10, 37), (37, 37)][quadrant]
    return dict(marker=[x, 2, z], clue=[24, 2, 36 if kind == "puzzle" else 10], pattern=pattern,
                kind="inscription" if kind in ("puzzle", "elite") or variant % 3 == 0 else "cache",
                text="saodg.secret.clue." + ("lanterns", "moss", "copper", "pillar")[pattern])


def write_structure(path, variant, kind, include_secret=True):
    palette = ["air", "stone_bricks", "deepslate_tiles", "cracked_stone_bricks", "chiseled_stone_bricks",
               "sea_lantern", "mossy_stone_bricks", "lodestone", "red_wool", "lime_wool", "blue_wool", "diamond_block", "gold_block",
               "oak_planks", "polished_deepslate", "cut_copper"]
    if kind == "puzzle":
        palette += ["lapis_block", "red_terracotta"]
    secret = secret_spec(variant, kind) if include_secret else None
    if secret:
        palette += ["gilded_blackstone", "waxed_cut_copper"]
    block_payload = bytearray()
    for y in range(24):
        for z in range(48):
            for x in range(48):
                state = 0
                if y == 0 or y == 12:
                    state = 1
                elif y == 1:
                    state = 2 if (x + z + variant) % 7 else 6
                elif 2 <= y < 12 and (x in (0, 47) or z in (0, 47)):
                    state = 1 if (x + y + z + variant) % 9 else 3
                    if y <= 6 and ((x in (0, 47) and 21 <= z <= 26) or (z in (0, 47) and 21 <= x <= 26)):
                        state = 0
                elif y == 11 and x % 12 == 6 and z % 12 == 6:
                    state = 5
                elif 2 <= y <= 4 + variant % 4 and (x, z) in {(8, 8), (39, 39), (8 + variant % 3, 39), (39, 8 + variant % 3)}:
                    state = 4
                if kind == "safe" and y == 1:
                    state = 13 if 4 <= x <= 43 and 4 <= z <= 43 else 1
                if kind == "boss" and y == 1 and ((x - 24) ** 2 + (z - 24) ** 2) // 25 % 2 == 0:
                    state = 14
                reserved = any(abs(x - px) <= 2 and abs(z - pz) <= 2 for px, pz in [(16, 30), (31, 30), (16, 36), (31, 36), (24, 24), (10, 10), (18, 18), (30, 18)])
                main_route = 21 <= x <= 26 or 21 <= z <= 26
                if kind in ("combat", "elite", "outpost", "boss") and not reserved and not main_route and 4 <= x <= 43 and 4 <= z <= 43:
                    pattern = variant % 4
                    obstruction = ((pattern == 0 and x in (12, 35) and 8 <= z <= 39)
                                   or (pattern == 1 and x % 12 == 6 and z % 12 == 6)
                                   or (pattern == 2 and (x in (14, 33) and 10 <= z <= 37 or z in (14, 33) and 10 <= x <= 37))
                                   or (pattern == 3 and (x + z) % 13 == 0))
                    cover_height = 6 if pattern == 1 else 2 if pattern == 2 else 3
                    if obstruction and 2 <= y <= cover_height:
                        state = 14 if kind == "elite" else 4
                if kind == "puzzle" and variant == 2 and 2 <= y < 11 and 8 <= x <= 38 and 8 <= z <= 32:
                    state = 0
                if kind == "puzzle" and y == 2:
                    controls = [(18, 24), (18, 16), (28, 16)] if variant == 2 else [(18, 16), (23, 16), (28, 16)]
                    if (x, z) in controls:
                        state = (8, 9, 10)[controls.index((x, z))]
                    if variant == 2 and (x, z) == (14, 24):
                        state = 11
                    if variant == 2 and (x, z) == (28, 24):
                        state = 12
                    if (x, z) == (23, 28):
                        state = 16
                    if (x, z) == (25, 28):
                        state = 17
                if secret:
                    sx, _, sz = secret["marker"]
                    cx, _, cz = secret["clue"]
                    pattern = secret["pattern"]
                    # A bounded, reachable alcove; no container, block entity, item or destructive interaction.
                    if abs(x - sx) <= 3 and abs(z - sz) <= 3 and 2 <= y <= 10:
                        state = 0
                    if pattern == 0 and y == 2 and (x, z) in ((sx - 2, sz), (sx + 2, sz)):
                        state = 5
                    if pattern == 1 and y == 1 and abs(x - sx) <= 1 and abs(z - sz) <= 1:
                        state = 6
                    if pattern == 2:
                        if y == 1 and abs(x - sx) <= 1 and z == sz:
                            state = palette.index("waxed_cut_copper")
                        if 2 <= y <= 3 and (x, z) in ((sx - 2, sz), (sx + 2, sz)):
                            state = 4
                    if pattern == 3 and 2 <= y <= 3 and abs(x - sx) <= 1 and z == sz - 1:
                        state = 3
                    if y == 2 and (x, z) == (sx, sz):
                        state = 7
                    if y == 2 and (x, z) == (cx, cz):
                        state = palette.index("gilded_blackstone")
                    if 3 <= y <= 4 and (x, z) in ((sx, sz), (cx, cz)):
                        state = 0
                point = b"\x03" + integer(3) + integer(x) + integer(y) + integer(z)
                block_payload += tag(9, "pos", point) + tag(3, "state", integer(state)) + b"\x00"
    root = b"\x0a\x00\x00" + tag(3, "DataVersion", integer(3465))
    root += tag(9, "size", b"\x03" + integer(3) + integer(48) + integer(24) + integer(48))
    root += tag(9, "palette", b"\x0a" + integer(len(palette)) + b"".join(tag(8, "Name", string("minecraft:" + name)) + b"\x00" for name in palette))
    root += tag(9, "blocks", b"\x0a" + integer(48 * 24 * 48) + block_payload)
    root += tag(9, "entities", b"\x0a" + integer(0)) + b"\x00"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(gzip.compress(root, mtime=0))


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=4) + "\n", encoding="utf-8")


pool = []
for kind, count in [("entrance", 1), ("combat", 12), ("elite", 3), ("puzzle", 3), ("safe", 2), ("outpost", 1), ("boss", 1)]:
    for index in range(1, count + 1):
        name = f"ruins/{kind}_{index:02}"
        room_id = "saodg:" + name
        pool.append(room_id)
        write_structure(ROOT / "structures" / (name + ".nbt"), index, kind)
        ports = [
            dict(id="north", min=[21, 2, 0], max=[26, 6, 0], facing="north"),
            dict(id="east", min=[47, 2, 21], max=[47, 6, 26], facing="east"),
            dict(id="south", min=[21, 2, 47], max=[26, 6, 47], facing="south"),
            dict(id="west", min=[0, 2, 21], max=[0, 6, 26], facing="west"),
        ]
        enemies = dict(combat=3, elite=2, outpost=4, boss=1).get(kind, 0)
        secret = secret_spec(index, kind)
        room = dict(schema_version=1, type=kind, template=room_id, footprint=[1, 1], size=[48, 24, 48],
                    rotations=[0, 90, 180, 270], ports=ports,
                    spawns=[[16, 2, 30], [31, 2, 30], [16, 2, 36], [31, 2, 36]], arrival=[24, 2, 24],
                    secrets=[secret["marker"]] if secret else [],
                    enemies=enemies, health=dict(combat=30, elite=65, outpost=45, boss=320).get(kind, 20),
                    attack=dict(combat=3, elite=5, outpost=4, boss=6).get(kind, 0))
        if kind == "outpost":
            room["spawns"] += [[22, 2, 30], [25, 2, 36]]
        if kind == "puzzle":
            room["schema_version"] = 2
            room["puzzle"] = ("runes", "light", "seals")[index - 1]
            room["puzzle_controls"] = [[18, 2, 24], [18, 2, 16], [28, 2, 16]] if index == 2 else [[18, 2, 16], [23, 2, 16], [28, 2, 16]]
            room["puzzle_scene"] = dict(clue=[23, 2, 28], reset=[25, 2, 28])
            if index == 2:
                room["puzzle_scene"].update(emitter=[14, 2, 24], receiver=[28, 2, 24])
        if kind == "boss":
            room["boss_seals"] = [[18, 2, 18], [30, 2, 18]]
            room["boss"] = "saodg:ruin_sentinel"
        if kind == "combat":
            room["encounter"] = "saodg:ruins/" + ("combat_light", "combat_skirmish", "combat_wave", "combat_guarded")[(index - 1) % 4]
        if kind == "elite":
            room["encounter"] = "saodg:ruins/elite"
        if kind == "outpost":
            room["encounter"] = "saodg:ruins/outpost"
        if secret:
            room["schema_version"] = 3
            room["secret_scenes"] = [dict(index=0, kind=secret["kind"], clue=secret["clue"], text=secret["text"])]
        write_json(ROOT / "rooms" / (name + ".json"), room)

# Logical rooms with sparse footprints. Every part writes only its own occupied cell.
families = [
    ("combat_l", "combat", [(0, 0), (1, 0), (0, 1)], "combat_skirmish"),
    ("combat_t", "combat", [(0, 0), (1, 0), (2, 0), (1, 1)], "combat_wave"),
    ("combat_cross", "combat", [(1, 0), (0, 1), (1, 1), (2, 1), (1, 2)], "combat_guarded"),
    ("elite_hall", "elite", [(0, 0), (1, 0), (0, 1), (1, 1)], "elite"),
    ("safe_gallery", "safe", [(0, 0), (1, 0)], None),
]
for family_index, (family, kind, cells, encounter) in enumerate(families):
    name = "ruins/" + family
    room_id = "saodg:" + name
    pool.append(room_id)
    width = max(x for x, z in cells) + 1
    depth = max(z for x, z in cells) + 1
    parts, ports = [], []
    for cx, cz in cells:
        part_name = name + f"/p{cx}{cz}"
        write_structure(ROOT / "structures" / (part_name + ".nbt"), family_index + 13, kind, include_secret=(cx, cz) == cells[0])
        parts.append(dict(template="saodg:" + part_name, offset=[cx * 48, 0, cz * 48]))
        faces = [("north", 0, -1, [21, 2, 0], [26, 6, 0]), ("east", 1, 0, [47, 2, 21], [47, 6, 26]),
                 ("south", 0, 1, [21, 2, 47], [26, 6, 47]), ("west", -1, 0, [0, 2, 21], [0, 6, 26])]
        for facing, dx, dz, minimum, maximum in faces:
            if (cx + dx, cz + dz) not in cells:
                ports.append(dict(id=f"{facing}_{cx}_{cz}", min=[minimum[0] + cx * 48, minimum[1], minimum[2] + cz * 48],
                                  max=[maximum[0] + cx * 48, maximum[1], maximum[2] + cz * 48], facing=facing))
    first_x, first_z = cells[0]
    secret = secret_spec(family_index + 13, kind)
    spawns = [[cx * 48 + 16, 2, cz * 48 + 30] for cx, cz in cells]
    while len(spawns) < 4:
        spawns.append([first_x * 48 + (31 if len(spawns) % 2 else 16), 2, first_z * 48 + 36])
    room = dict(schema_version=1, type=kind, parts=parts, footprint=[width, depth], cells=cells, size=[width * 48, 24, depth * 48],
                rotations=[0, 90, 180, 270], ports=ports, spawns=spawns, arrival=[first_x * 48 + 24, 2, first_z * 48 + 24],
                secrets=[[first_x * 48 + secret["marker"][0], 2, first_z * 48 + secret["marker"][2]]] if secret else [],
                enemies=0 if kind == "safe" else 4, health=45 if kind == "combat" else 75, attack=4)
    if encounter:
        room["encounter"] = "saodg:ruins/" + encounter
    if secret:
        room["schema_version"] = 3
        room["secret_scenes"] = [dict(index=0, kind=secret["kind"], clue=[first_x * 48 + secret["clue"][0], 2, first_z * 48 + secret["clue"][2]], text=secret["text"])]
    write_json(ROOT / "rooms" / (name + ".json"), room)

def behavior(role):
    settings = {
        "vanguard": (24, 32, 3.8, 3.5, 0.8, 50, 1.15, 0.20, False),
        "duelist": (18, 26, 5.5, 5.0, 0.65, 50, 0.9, 0.27, False),
        "channeler": (40, 40, 14.0, 2.75, 0.8, 50, 1.1, 0.18, True),
    }
    windup, recovery, engage, extent, width, angle, damage, speed, interruptible = settings[role]
    return dict(role=role, windup_ticks=windup, recovery_ticks=recovery, engage_range=engage, extent=extent,
                half_width=width, half_angle_degrees=angle, damage_scale=damage, movement_speed=speed, interruptible=interruptible)

def wave(count, health, attack, prepare=0, timeout=6000, roles=("vanguard",), starred=None):
    return dict(entity="saodg:ruins_enemy", count=count, health=health, attack=attack, prepare_ticks=prepare,
                timeout_ticks=timeout, behaviors=[behavior(role) for role in roles], starred_count=count if starred is None else starred)

encounters = {
    "combat_light": [wave(4, 28, 3, starred=2)],
    "combat_skirmish": [wave(4, 32, 3, roles=("vanguard", "duelist", "vanguard"), starred=2)],
    "combat_wave": [wave(4, 30, 3, roles=("vanguard", "channeler", "duelist"), starred=2)],
    "combat_guarded": [wave(4, 36, 4, roles=("vanguard", "vanguard", "duelist", "channeler"), starred=2)],
    "elite": [wave(3, 75, 5, 0, 7200, roles=("duelist", "channeler"), starred=2), wave(2, 80, 5, 60, 7200, roles=("channeler", "duelist"), starred=2)],
    "outpost": [wave(4, 45, 4, roles=("vanguard", "duelist"), starred=2), wave(4, 50, 5, 80, roles=("vanguard", "duelist", "channeler", "channeler"), starred=2)],
}
for name, waves in encounters.items():
    write_json(ROOT / "encounters/ruins" / (name + ".json"), dict(schema_version=3, content_version="ruins-encounters-4", waves=waves))
write_json(ROOT / "dungeon_bosses/ruin_sentinel.json", dict(schema_version=2, content_version="ruin-sentinel-2", health=320, attack=6,
           first_threshold=0.7, final_threshold=0.35, intermission_ticks=1200,
           guards=dict(count=2, health=30, attack=3), cadence=dict(charge_ticks=12, second_charges=2, chain_recovery_ticks=35, final_window_ticks=90, targeted_slam=True), attacks=dict(windup_ticks=30, first_interval=100, second_interval=80,
           final_interval=60, cleave_radius=6, slam_radius=5, charge_distance=6, charge_width=1.5)))

difficulties = {}
for difficulty, combats, elites, puzzles, target, limit in [("trial", 4, 1, 1, 12, 25), ("standard", 7, 2, 2, 18, 30), ("elite", 8, 3, 2, 22, 35)]:
    sequence = ["entrance"] + ["combat"] * combats + ["elite"] * elites + ["puzzle"] * puzzles + ["safe", "outpost", "boss"]
    prerequisite = {"trial": None, "standard": "trial", "elite": "standard"}[difficulty]
    admission = dict(minimum_dungeon_level=1, requires_clears=[] if prerequisite is None else [dict(dungeon="saodg:ruins_01", difficulty=prerequisite, count=1)])
    guide = dict(overview="saodg.guide.ruins." + difficulty, preparation="saodg.guide.ruins.preparation", rewards="saodg.guide.rewards_default")
    difficulties[difficulty] = dict(sequence=sequence, target_ticks=target * 1200, limit_ticks=limit * 1200, admission=admission, guide=guide)
write_json(ROOT / "dungeons/ruins_01.json", dict(schema_version=2, content_version="ruins-dev-21", display_name="dungeon.saodg.ruins_01",
           party=dict(min=1, max=4), layout=dict(grid=[6, 6], cell_size=48, attempt_limit=32, room_pool=pool),
           reward_profile="saodg:ruins_01", development_material_reward_profile="saodg:ruins_materials_dev", difficulties=difficulties))
print(f"Generated {len(pool)} original development rooms")
