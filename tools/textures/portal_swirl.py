"""Draws the two animated portal swirls and the shared rim gradient used by PortalModel.

Usage: python tools/textures/portal_swirl.py
Needs numpy and Pillow. The output is deterministic; every moving part completes whole turns per loop, so the last frame
runs into the first without a jump.
"""
from pathlib import Path

import numpy as np
from PIL import Image

SIZE, FRAMES = 96, 24
OUT = Path(__file__).resolve().parents[2] / "src/main/resources/assets/saodg/textures/block"
PALETTES = {
    # dark well, body, arms, foam, core
    "blood_portal_swirl": [(26, 4, 40), (86, 14, 104), (170, 34, 168), (240, 96, 214), (255, 226, 250)],
    "exit_portal_swirl": [(4, 26, 44), (10, 74, 104), (24, 150, 176), (110, 226, 232), (236, 255, 252)],
}


def swirl(t: float) -> tuple[np.ndarray, np.ndarray]:
    axis = (np.arange(SIZE) + 0.5) / SIZE * 2 - 1
    x, y = np.meshgrid(axis, axis)
    r = np.hypot(x, y)
    angle, depth, turn = np.arctan2(y, x), np.log(r + 0.10), 2 * np.pi * t
    # Constant phase runs towards the centre as t grows: the surface is drawn in, it does not just spin.
    warp = np.sin(5 * angle - 3.1 * depth + 2 * turn) * 0.55 + np.sin(2 * angle + 9.0 * depth + 3 * turn) * 0.35
    arms = np.sin(3 * angle + 5.2 * depth + turn + warp)
    fine = np.sin(7 * angle + 11.0 * depth + 2 * turn + 1.7 * arms)
    value = 0.40 + 0.27 * arms + 0.13 * fine
    value += 0.62 * np.exp(-((r / 0.20) ** 2)) + 0.10 * np.exp(-((r / 0.55) ** 2)) - 0.12 * np.clip(r - 0.75, 0, 1)
    return np.clip(value, 0, 1), r


def paint(colors: list[tuple[int, int, int]]) -> Image.Image:
    stops = np.array(colors, dtype=float)
    bayer = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16 - 0.5
    dither = np.tile(bayer, (SIZE // 4, SIZE // 4))
    sheet = np.zeros((SIZE * FRAMES, SIZE, 4), dtype=np.uint8)
    for frame in range(FRAMES):
        value, radius = swirl(frame / FRAMES)
        steps = 14
        level = np.clip(np.round(value * steps + dither * 0.9) / steps, 0, 1) * (len(stops) - 1)
        low = np.minimum(level.astype(int), len(stops) - 2)
        color = stops[low] + (stops[low + 1] - stops[low]) * (level - low)[..., None]
        alpha = np.clip(190 + 60 * value - 20 * np.clip(radius - 0.6, 0, 1), 0, 250)
        sheet[frame * SIZE:(frame + 1) * SIZE] = np.dstack([color, alpha]).astype(np.uint8)
    return Image.fromarray(sheet, "RGBA")


def main() -> None:
    for name, colors in PALETTES.items():
        paint(colors).save(OUT / f"{name}.png", optimize=True)
        (OUT / f"{name}.png.mcmeta").write_text('{ "animation": { "frametime": 3, "interpolate": true } }\n', encoding="utf-8")
    # One pane: an opaque line along the first row, light that fades inwards over a third of a block, then nothing.
    rim = np.zeros((48, 48, 4), dtype=np.uint8)
    rim[..., :3] = 255
    for row in range(17):
        rim[row, :, 3] = 255 if row == 0 else int(205 * (1 - row / 17) ** 2.2)
    Image.fromarray(rim, "RGBA").save(OUT / "portal_rim.png", optimize=True)


if __name__ == "__main__":
    main()
