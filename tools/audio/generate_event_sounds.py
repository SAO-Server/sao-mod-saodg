"""Original, deterministic mono sound design; requires numpy and ffmpeg on PATH.

No recordings or third-party samples are used. Run from any directory.
"""
from pathlib import Path
import argparse
import json
import shutil
import subprocess
import tempfile
import wave

import numpy as np


ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "src/main/resources/assets/saodg"
RATE = 44100
RNG = np.random.default_rng(20261031)


def blank(seconds):
    return np.zeros(round(seconds * RATE))


def add(track, voice, start=0):
    offset = round(start * RATE)
    count = min(len(voice), len(track) - offset)
    track[offset:offset + count] += voice[:count]


def tone(frequency, seconds, gain=.3, decay=5, metallic=False):
    t = np.arange(round(seconds * RATE)) / RATE
    envelope = (1 - np.exp(-t * 500)) * np.exp(-t * decay)
    voice = np.sin(2 * np.pi * frequency * t)
    if metallic:
        voice += .42 * np.sin(2 * np.pi * frequency * 2.76 * t)
        voice += .18 * np.sin(2 * np.pi * frequency * 5.41 * t)
    return gain * envelope * voice


def air(seconds, gain=.3):
    noise = RNG.normal(0, 1, round(seconds * RATE))
    # Smooth the high end and remove rumble for a soft wind texture.
    noise = np.convolve(noise, np.ones(7) / 7, mode="same")
    noise -= np.convolve(noise, np.ones(181) / 181, mode="same")
    return gain * noise


def chime(notes, spacing=.12, length=.45):
    track = blank(spacing * (len(notes) - 1) + length + .08)
    for i, frequency in enumerate(notes):
        add(track, tone(frequency, length, .3, 7, True), spacing * i)
    return track


def portal_wind():
    seconds = 1.65
    t = np.arange(round(seconds * RATE)) / RATE
    # Fast intake into a full gust, then a long airy release. No melodic chime.
    envelope = (1 - np.exp(-t * 26)) * np.exp(-t * 2.8)
    swell = np.exp(-((t - .26) / .19) ** 2)
    track = air(seconds, 1.5) * (envelope + .8 * swell)
    low = RNG.normal(0, 1, len(t))
    low = np.convolve(low, np.ones(97) / 97, mode="same")
    track += low * envelope * 1.6
    track += .08 * np.sin(2 * np.pi * (125 * t - 24 * t * t)) * envelope
    return track


def design():
    whoosh = blank(.68)
    t = np.arange(len(whoosh)) / RATE
    whoosh += air(.68, 1.1) * np.sin(np.pi * t / .68) ** 2
    phase = 2 * np.pi * (150 * t + 380 * t * t)
    whoosh += .10 * np.sin(phase) * np.sin(np.pi * t / .68) ** 3
    gate = blank(.92)
    for start, frequency in zip([0, .15, .29, .44, .60], [230, 200, 176, 152, 115]):
        add(gate, tone(frequency, .30, .4, 17, True), start)
        click = air(.12, .75) * np.exp(-np.arange(round(.12 * RATE)) / RATE * 55)
        add(gate, click, start)
    add(gate, tone(65, .75, .18, 4), .08)
    warning = blank(1.2)
    for start in [0, .36]:
        add(warning, tone(110, .8, .3, 4, True), start)
        add(warning, tone(116.54, .8, .14, 4), start)
    return {
        "teleport": (whoosh, "传送气流掠过"),
        "door_open": (gate, "机关门咔咔开启"),
        "door_locked": (chime([98, 92.5], .09, .22), "门锁受阻"),
        "room_clear": (chime([523.25, 659.25, 783.99]), "房间挑战完成"),
        "key_spawn": (chime([880, 1174.66], .08), "副本钥匙出现"),
        "key_pickup": (chime([659.25, 880, 1318.51], .09), "副本钥匙收集"),
        "puzzle_click": (tone(320, .16, .4, 32, True), "解谜机关转动"),
        "puzzle_reset": (chime([587.33, 440, 293.66], .065, .25), "解谜机关复位"),
        "secret_found": (chime([739.99, 987.77, 1479.98], .14, .7), "发现隐藏遗物"),
        "boss_warning": (warning, "首领力量涌动"),
        "seal_activate": (chime([392, 783.99, 1174.66], .06, .6), "首领封印激活"),
        "victory": (chime([523.25, 659.25, 783.99, 1046.50], .18, .85), "副本挑战胜利"),
        "defeat": (chime([293.66, 261.63, 196], .23, .7), "副本挑战失败"),
        "reward_claim": (chime([1046.50, 1318.51, 1567.98], .07, .4), "奖励确认到账"),
        "rune_portal_open": (portal_wind(), "符文传送门风啸开启"),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--only", nargs="+", help="Encode only these cues; refresh the full definitions and subtitles")
    args = parser.parse_args()
    encoder = shutil.which("ffmpeg")
    if not encoder:
        raise SystemExit("ffmpeg is required")
    output = ASSETS / "sounds/events"
    output.mkdir(parents=True, exist_ok=True)
    entries = {}
    subtitles = {}
    designs = design()
    if args.only and set(args.only) - designs.keys():
        parser.error("Unknown cues: " + ", ".join(sorted(set(args.only) - designs.keys())))
    generated = 0
    with tempfile.TemporaryDirectory(prefix="saodg-sounds-") as temp:
        for name, (track, subtitle) in designs.items():
            sound = {"name": f"saodg:events/{name}", "attenuation_distance": 48} if name == "rune_portal_open" else f"saodg:events/{name}"
            entries[name] = {"subtitle": f"subtitles.saodg.{name}", "sounds": [sound]}
            subtitles[f"subtitles.saodg.{name}"] = subtitle
            if args.only and name not in args.only:
                continue
            # Fade both boundaries; cap peaks with headroom, preserve relative dynamics.
            fade = min(round(.012 * RATE), len(track) // 2)
            track[:fade] *= np.linspace(0, 1, fade)
            track[-fade:] *= np.linspace(1, 0, fade)
            track *= .72 / max(.72, float(np.max(np.abs(track))))
            source = Path(temp) / f"{name}.wav"
            with wave.open(str(source), "wb") as audio:
                audio.setnchannels(1)
                audio.setsampwidth(2)
                audio.setframerate(RATE)
                audio.writeframes((track * 32767).astype("<i2").tobytes())
            subprocess.run([encoder, "-hide_banner", "-loglevel", "error", "-y", "-i", str(source),
                            "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1", str(output / f"{name}.ogg")], check=True)
            generated += 1
    # Combat cues are recordings, not generated here: carry their entries over.
    current = json.loads((ASSETS / "sounds.json").read_text(encoding="utf-8"))
    entries.update({name: entry for name, entry in current.items() if name.startswith("combat_")})
    (ASSETS / "sounds.json").write_text(json.dumps(entries, ensure_ascii=False, indent=4) + "\n", encoding="utf-8")
    # Keep the canonical language file's existing ordering and formatting.
    language = ASSETS / "lang/zh_cn.json"
    text = language.read_text(encoding="utf-8").rstrip()
    missing = {key: value for key, value in subtitles.items() if key not in json.loads(text)}
    if missing:
        language.write_text(text[:-1].rstrip() + ",\n" + json.dumps(missing, ensure_ascii=False, indent=4)[2:] + "\n", encoding="utf-8")
    print(f"Generated {generated} original mono Vorbis sounds in {output}")


if __name__ == "__main__":
    main()
