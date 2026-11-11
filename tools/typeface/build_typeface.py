#!/usr/bin/env python3
"""Builds assets/saodg/typeface/rounded-menu.bin, the one outline file the SAODG windows read.

Inputs (neither is in this repository):
  --cjk   cjk-rounded-menu.bin from the SAO interface mod, a subset of Resource Han Rounded Medium (SIL OFL 1.1)
  --latin ResourceHanRoundedCN-Medium.ttf, v0.990 official release, RHR-CN-0.990.7z,
          sha256 e7005f7b4a7a0b8352d32c4a1358ff47564eb73be7fdb2db00d9f792755e9dc7

Keeps Simplified Chinese forms for every code the source has, kana and punctuation, drops Hangul and the other regional
forms, and adds the same font's proportional Latin, Greek and Cyrillic. Needs fontTools. The output name carries no
Reserved Font Name (OFL clause 3); the licence text is OFL-resource-han-rounded.txt beside it.

Format: big-endian header 'SAOC', version 1, units per em, code count, glyph count, ascent, descent; varint code deltas;
a region count of 0; varint (glyph delta, advance) pairs for advances other than one em; block size, block count, block
offsets; deflated blocks of varint-length outlines. Glyph i is code i. Read by cn.saodg.client.ui.type.OutlineFace.
"""
import argparse, struct, zlib, hashlib, sys
from fontTools.ttLib import TTFont
from fontTools.pens.basePen import BasePen

def var(n):
    b = bytearray()
    while n > 127: b.append((n & 127) | 128); n >>= 7
    b.append(n); return bytes(b)
def zig(n): return var((n << 1) ^ (n >> 63))

class Source:
    def __init__(self, path):
        self.d = open(path, 'rb').read(); self.at = 0
        assert self.i32() == 0x53414f43 and self.i32() == 1
        self.upm = self.i32(); n = self.i32(); self.glyphs = self.i32(); self.ascent = self.i32(); self.descent = self.i32()
        p = 0; self.codes = []
        for _ in range(n): p += self.var(); self.codes.append(p)
        self.regions = {}
        for _ in range(self.u8()):
            rid = self.u8(); p = 0; forms = {}
            for _ in range(self.var()): p += self.var(); forms[p] = self.var()
            self.regions[rid] = forms
        self.advance = {}; p = 0
        for _ in range(self.var()): p += self.var(); self.advance[p] = self.var()
        self.block = self.i32(); count = self.i32(); off = [self.i32() for _ in range(count + 1)]; area = self.at
        self.outlines = []
        for b in range(count):
            raw = zlib.decompress(self.d[area + off[b]:area + off[b + 1]]); at = 0
            while at < len(raw):
                self.d2 = raw; size, at = varat(raw, at); self.outlines.append(raw[at:at + size]); at += size
        assert len(self.outlines) == self.glyphs
    def u8(self): v = self.d[self.at]; self.at += 1; return v
    def i32(self): v = struct.unpack_from('>i', self.d, self.at)[0]; self.at += 4; return v
    def var(self): v, self.at = varat(self.d, self.at); return v
def varat(d, at):
    v = s = 0
    while True:
        b = d[at]; at += 1; v |= (b & 127) << s; s += 7
        if b < 128: return v, at

class Outline(BasePen):
    def __init__(self, gs, dx=0): super().__init__(gs); self.contours = []; self.cur = None; self.dx = dx
    def at(self, p): return (round(p[0] + self.dx), round(p[1]))
    def _moveTo(self, p): self.cur = [self.at(p), []]
    def _lineTo(self, p): self.cur[1].append((0, [self.at(p)]))
    def _curveToOne(self, a, b, c): self.cur[1].append((1, [self.at(q) for q in (a, b, c)]))
    def _closePath(self):
        if self.cur and self.cur[1]: self.contours.append(self.cur)
        self.cur = None
    def _endPath(self): self._closePath()
def encode(gs, name, dx=0):
    p = Outline(gs, dx); gs[name].draw(p); b = bytearray(var(len(p.contours))); sx = sy = 0
    for (x, y), segments in p.contours:
        b += var(len(segments)); kinds = bytearray((len(segments) + 7) // 8)
        for i, (k, _) in enumerate(segments): kinds[i >> 3] |= k << (i & 7)
        b += kinds + zig(x - sx) + zig(y - sy); sx, sy = x, y
        for _, pts in segments:
            for a, c in pts: b += zig(a - x) + zig(c - y); x, y = a, c
    return bytes(b)

LATIN = [*range(0x20, 0x7f), *range(0xa0, 0x180), *range(0x391, 0x3ca), *range(0x400, 0x460),
         0x2013, 0x2014, 0x2018, 0x2019, 0x201c, 0x201d, 0x2022, 0x2026, 0x2039, 0x203a, 0x20ac, 0x2122]
# This Chinese master sets these two full width; between Latin words and numbers they sit narrow, centred on the new advance.
NARROW = {0xb7: 380, 0xd7: 620}
def keep(code):
    if 0x1100 <= code <= 0x11ff or 0x3130 <= code <= 0x318f or 0xa960 <= code <= 0xa97f or 0xac00 <= code <= 0xd7ff: return False   # Hangul
    return True

ap = argparse.ArgumentParser(); ap.add_argument('--cjk', required=True); ap.add_argument('--latin', required=True); ap.add_argument('--out', required=True)
a = ap.parse_args()
src = Source(a.cjk); font = TTFont(a.latin); gs = font.getGlyphSet(); cmap = font.getBestCmap(); hmtx = font['hmtx']
assert font['head'].unitsPerEm == src.upm
glyphs = {}
for i, code in enumerate(src.codes):
    if not keep(code): continue
    g = src.regions.get(0, {}).get(i, i)
    glyphs[code] = (src.advance.get(g, src.upm), src.outlines[g])
latin = 0
for code in LATIN:
    if code in cmap and code not in glyphs:
        glyphs[code] = (hmtx[cmap[code]][0], encode(gs, cmap[code])); latin += 1
    elif code in cmap and code < 0x2000:      # proportional beats the source's few full-width forms in this range
        glyphs[code] = (hmtx[cmap[code]][0], encode(gs, cmap[code]))
    if code in NARROW and code in cmap:
        wide = hmtx[cmap[code]][0]; glyphs[code] = (NARROW[code], encode(gs, cmap[code], (NARROW[code] - wide) // 2))
codes = sorted(glyphs)
head = bytearray(b'SAOC') + struct.pack('>6i', 1, src.upm, len(codes), len(codes), src.ascent, src.descent)
prev = 0
for c in codes: head += var(c - prev); prev = c
head.append(0)
odd = [(i, glyphs[c][0]) for i, c in enumerate(codes) if glyphs[c][0] != src.upm]; head += var(len(odd)); prev = 0
for i, adv in odd: head += var(i - prev) + var(adv); prev = i
area = bytearray(); off = [0]; BLOCK = 128
for i in range(0, len(codes), BLOCK):
    area += zlib.compress(b''.join(var(len(glyphs[c][1])) + glyphs[c][1] for c in codes[i:i + BLOCK]), 9); off.append(len(area))
head += struct.pack('>2i', BLOCK, len(off) - 1) + b''.join(struct.pack('>i', o) for o in off)
data = bytes(head + area); open(a.out, 'wb').write(data)
print(f'{a.out}: {len(data)} bytes, {len(codes)} codes, {latin} added from the Latin source, sha256 {hashlib.sha256(data).hexdigest()}')
