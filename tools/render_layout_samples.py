"""Render samples exported from the actual Java generator; this tool never generates a graph."""
import json
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
source = ROOT / "build/layout-samples" / (sys.argv[1] if len(sys.argv) > 1 else "layouts.json")
samples = json.loads(source.read_text(encoding="utf-8"))
seeds = list(dict.fromkeys(sample["layout"]["seed"] for sample in samples))
font_file = Path("C:/Windows/Fonts/msyh.ttc")
font = ImageFont.truetype(str(font_file), 14)
title = ImageFont.truetype(str(font_file), 19)
small = ImageFont.truetype(str(font_file), 12)
image = Image.new("RGB", (1030, 180 + 360 * len(seeds)), "#101827")
draw = ImageDraw.Draw(image)
draw.text((24, 16), f'主路规划 · {samples[0].get("version", "0.37.0-dev 已游玩记录")}：固定起点 → 唯一主路 → 血房', font=title, fill="#f1f5f9")
draw.text((24, 48), "真实 Java 生成器输出｜黄线为主路，黑方块为钥匙门；首领场地独立生成，仅由血房传送进入", font=small, fill="#b7c5d7")
colors = {"ENTRANCE": "#347c60", "SAFE": "#327d99", "OUTPOST": "#b64d5e", "BOSS": "#702f42"}
labels = {"ENTRANCE": "起", "SAFE": "安", "OUTPOST": "血", "BOSS": "王", "COMBAT": "战", "ELITE": "精", "PUZZLE": "谜"}
names = {"trial": "试炼", "standard": "标准", "elite": "精锐"}
for sample in samples:
    col = ["trial", "standard", "elite"].index(sample["difficulty"])
    row = seeds.index(sample["layout"]["seed"])
    ox, oy, size = 24 + col * 340, 124 + row * 360, 46
    draw.text((ox, oy - 42), names[sample["difficulty"]], font=title, fill="#e3edf8")
    draw.text((ox, oy - 17), f'种子 {sample["layout"]["seed"]}', font=small, fill="#b7c5d7")
    layout, route = sample["layout"], sample["route"]
    rooms = {room["index"]: room for room in layout["rooms"]}
    for x in range(6):
        for z in range(6):
            draw.rectangle((ox + x * size, oy + z * size, ox + (x + 1) * size - 1, oy + (z + 1) * size - 1), fill="#1d293b", outline="#26364c")
    def center(room):
        cells = room["shape"]["cells"]
        return (ox + (room["origin"]["x"] + sum(c["x"] + .5 for c in cells) / len(cells)) * size,
                oy + (room["origin"]["z"] + sum(c["z"] + .5 for c in cells) / len(cells)) * size)
    for room in rooms.values():
        if room["kind"] == "BOSS" and room["origin"]["x"] >= 6:
            continue
        color = colors.get(room["kind"], "#806c37" if room["index"] in route["rooms"] else "#42536c")
        geometry = sample.get("map", {}).get(str(room["index"]))
        if geometry:
            for rect in geometry["fills"]:
                draw.rectangle((ox + rect["x0"], oy + rect["y0"], ox + rect["x1"] - 1, oy + rect["y1"] - 1), fill=color)
        else:
            for cell in room["shape"]["cells"]:
                x, z = room["origin"]["x"] + cell["x"], room["origin"]["z"] + cell["z"]
                draw.rectangle((ox + x * size + 2, oy + z * size + 2, ox + (x + 1) * size - 3, oy + (z + 1) * size - 3), fill=color)
    for index, link in enumerate(layout["links"]):
        if link.get("portal"):
            continue
        a, b = rooms[link["a"]], rooms[link["b"]]
        pa, pb = center(a), center(b)
        main = link["a"] in route["rooms"] and link["b"] in route["rooms"]
        draw.line((pa, pb), fill="#f3cf6b" if main else "#ee8294" if link["bossLock"] else "#99b0ce", width=4 if main else 2)
        if str(index) in route["keySources"]:
            mx, my = (pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2
            draw.rectangle((mx - 5, my - 5, mx + 5, my + 5), fill="#111827", outline="#e2e8f0", width=2)
    for room in rooms.values():
        if room["kind"] == "BOSS" and room["origin"]["x"] >= 6:
            draw.text((ox, oy + 306), f'独立首领场地：王{room["index"] + 1} · 传送进入', font=small, fill="#ee8294")
            continue
        cx, cy = center(room)
        text = f'{labels[room["kind"]]}{room["index"] + 1}'
        draw.rectangle((cx - 18, cy - 11, cx + 18, cy + 11), fill=colors.get(room["kind"], "#6d592a" if room["index"] in route["rooms"] else "#304159"))
        draw.text((cx - 16, cy - 10), text, font=font, fill="#ffffff")
    draw.text((ox, oy + 286), "主路：" + " → ".join(str(i + 1) for i in route["rooms"]), font=small, fill="#f3cf6b")
draw.text((24, image.height - 50), "起＝固定起点  安＝安全房  血＝血房  王＝首领；灰蓝色房间是支路。此图仅供开发审阅，玩家地图仍隐藏未探索房间。", font=small, fill="#b7c5d7")
output = ROOT / "build/layout-samples" / (source.with_suffix(".png").name if source.name != "layouts.json" else "spine-layouts.png")
image.save(output)
print(output)
