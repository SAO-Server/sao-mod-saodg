package cn.saodg.client.ui;

import java.util.List;

/**
 * The reward chest window (地牢奖励箱) as an SAO reward window: holographic rim and corner brackets, a light sweep when
 * it opens, tier cards with depth and their own glow (普通 silver, 精良 cyan, 珍藏 gold), wells that light up in turn,
 * game chips for cost / XP / Kol. Pure, shared with the preview sheets.
 */
public final class RewardChestPaint {
    private RewardChestPaint() {}
    public static final int HEADER = 30;
    /** Window bottom sits this far under the claim row when no notice line is showing. */
    public static final int TRIM = 28;
    public static final int HOLO = 0xFF7FE3F5;

    /** Tier glow colours. */
    public static int glow(String tier) {
        return switch (tier) { case "common" -> 0xFFB9C4CF; case "fine" -> 0xFF3FC0F2; case "treasured" -> 0xFFF4B731; default -> 0xFF9AA4B4; };
    }

    // ---- window ----
    /** The sheet with a footer band from {@code footerTop}, holographic rim, corner brackets and the opening sweep ({@code age} since open). */
    public static void window(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float footerTop, long age, long now) {
        SaoPainter.window(s, p, x, y, w, h, HEADER, Math.max(0, y + h - footerTop));
        rim(s, x, y, w, h, now, 1);
        if (age < 900) { sweep(s, x, y + HEADER, w, Math.max(0, footerTop - y - HEADER), age / 900F, 0xFFFFFFFF, .42F); }
    }
    /** Prismatic hairline just outside the sheet plus cyan corner brackets. */
    public static void rim(SaoSurface s, float x, float y, float w, float h, long now, float o) {
        int n = 24; float seg = w / n;
        for (int i = 0; i < n; i++) {
            float hue = (i / (float) n + now / 5000F) % 1F; int c = SaoPalette.alpha(hsv(hue, .45F, 1), .55F * o);
            s.fill(x + i * seg, y - 1.25F, x + (i + 1) * seg, y - .5F, c);
            s.fill(x + w - (i + 1) * seg, y + h + .5F, x + w - i * seg, y + h + 1.25F, c);
        }
        s.fill(x - 1.25F, y, x - .5F, y + h, SaoPalette.alpha(HOLO, .45F * o)); s.fill(x + w + .5F, y, x + w + 1.25F, y + h, SaoPalette.alpha(HOLO, .45F * o));
        int b = SaoPalette.alpha(HOLO, .95F * o); float L = 11, t = 1.25F, d = 3.5F;
        for (int cx = 0; cx < 2; cx++) for (int cy = 0; cy < 2; cy++) {
            float px = cx == 0 ? x - d : x + w + d, py = cy == 0 ? y - d : y + h + d, sx = cx == 0 ? 1 : -1, sy = cy == 0 ? 1 : -1;
            s.fill(Math.min(px, px + sx * L), Math.min(py, py + sy * t), Math.max(px, px + sx * L), Math.max(py, py + sy * t), b);
            s.fill(Math.min(px, px + sx * t), Math.min(py, py + sy * L), Math.max(px, px + sx * t), Math.max(py, py + sy * L), b);
        }
    }
    /** A slanted light band crossing the rectangle at progress {@code k} 0..1 (sliced so it never leaves the rectangle). */
    public static void sweep(SaoSurface s, float x, float y, float w, float h, float k, int color, float strength) {
        if (k <= 0 || k >= 1 || h <= 0) { return; }
        float band = 34, slant = .45F, travel = w + band + h * slant, base = x - band - h * slant + travel * ease(k);
        float fade = strength * (float) Math.sin(Math.PI * k);
        for (float yy = 0; yy < h; yy += 1.5F) {
            float bx = base + (h - yy) * slant, step = Math.min(1.5F, h - yy);
            for (int layer = 0; layer < 3; layer++) {
                float inset = layer * band / 6F, x0 = Math.max(x, bx + inset), x1 = Math.min(x + w, bx + band - inset);
                if (x1 > x0) { s.fill(x0, y + yy, x1, y + yy + step, SaoPalette.alpha(color, fade * (.25F + layer * .3F))); }
            }
        }
    }
    /** Rainbow sheen band (the anime's prismatic wash after a kill). */
    public static void prism(SaoSurface s, float x, float y, float w, float h, float k, float strength) {
        if (k <= 0 || k >= 1 || h <= 0) { return; }
        float band = 70, slant = .6F, travel = w + band + h * slant, base = x - band - h * slant + travel * ease(k), fade = strength * (float) Math.sin(Math.PI * k);
        for (float yy = 0; yy < h; yy += 1.5F) {
            float bx = base + (h - yy) * slant, step = Math.min(1.5F, h - yy);
            for (int i = 0; i < 7; i++) {
                float x0 = Math.max(x, bx + i * band / 7), x1 = Math.min(x + w, bx + (i + 1) * band / 7);
                if (x1 > x0) { s.fill(x0, y + yy, x1, y + yy + step, SaoPalette.alpha(hsv(i / 7F, .55F, 1), fade)); }
            }
        }
    }

    /** "◆ 地牢奖励箱 ◆": diamonds either side of a title {@code titleWidth} wide. */
    public static void titleMarks(SaoSurface s, SaoPalette p, float cx, float y, float titleWidth) {
        SaoPainter.diamond(s, cx - titleWidth / 2 - 8, y + 3.5F, 2.6F, p.amber()); SaoPainter.diamond(s, cx + titleWidth / 2 + 8, y + 3.5F, 2.6F, p.amber());
    }
    /** "选择宝箱档位" between two diamonds. */
    public static void subtitle(SaoSurface s, SaoPalette p, String text, float cx, float y) {
        float w = s.textWidth(text); s.text(text, Math.round(cx - w / 2), y, p.muted());
        SaoPainter.diamond(s, cx - w / 2 - 7, y + 3.5F, 2.4F, p.amber()); SaoPainter.diamond(s, cx + w / 2 + 7, y + 3.5F, 2.4F, p.amber());
    }
    public static void section(SaoSurface s, SaoPalette p, String label, float x, float y, float w) { SaoPainter.section(s, p, label, x, y, w); }

    // ---- tier card ----
    /**
     * A raised tier card: drop shadow, tier halo, gradient body with a bevel, tier stripe and gem, a light pillar behind the
     * chest when chosen, sparkles on the rarer tiers, the name on the foot band (amber when chosen). The chest icon is the
     * caller's sprite, drawn over the art area (see {@link #tierArt}).
     */
    public static void tierCard(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String label, String tier,
                                boolean chosen, boolean hover, boolean enabled, long now, float o) {
        int accent = glow(tier); o *= enabled || chosen ? 1 : .5F;
        float lift = chosen ? 2 : hover && enabled ? 1 : 0; y -= lift;
        float pulse = SaoPainter.pulse(now, 1800);
        for (int i = 1; i <= 4; i++) { s.fill(x + i * .3F, y + h + i * .6F - .6F, x + w - i * .3F, y + h + i * .6F + lift * .5F, SaoPalette.alpha(0x30000000, o * (1 - i / 5F))); }
        int halo = chosen ? 3 : 1;
        for (int i = 0; i < halo; i++) {
            float d = 1.5F + i * 2 + (chosen ? pulse * 1.2F : 0);
            SaoPainter.outline(s, x - d, y - d, w + 2 * d, h + 2 * d, 1, SaoPalette.alpha(accent, o * (chosen ? .45F - i * .13F : .22F)));
        }
        int top = p.dark() ? 0xFF35405A : 0xFFFFFFFF, bottom = p.dark() ? 0xFF1B2232 : 0xFFDFE2E5;
        top = SaoPalette.mix(top, accent, .08F); bottom = SaoPalette.mix(bottom, accent, chosen ? .16F : .08F);
        for (int i = 0; i < 6; i++) { float t = i / 6F; s.fill(x, y + h * t, x + w, y + h * (t + 1 / 6F), SaoPalette.alpha(SaoPalette.mix(top, bottom, t), o)); }
        s.fill(x, y, x + w, y + .75F, SaoPalette.alpha(0xFFFFFFFF, o * (p.dark() ? .35F : .95F)));
        s.fill(x, y, x + w, y + 2.2F, SaoPalette.alpha(accent, o));
        SaoPainter.diamond(s, x + w / 2, y + 2.2F, 3, SaoPalette.alpha(accent, o)); SaoPainter.diamond(s, x + w / 2 - .6F, y + 1.6F, 1, SaoPalette.alpha(0xFFFFFFFF, o * .9F));
        float foot = 11, cx = x + w / 2, cy = y + 3 + (h - foot - 3) / 2F;
        SaoPainter.disk(s, cx, cy, Math.min(w, h - foot) * .38F, SaoPalette.alpha(accent, o * (chosen ? .2F + .12F * pulse : hover ? .16F : .1F)));
        if (chosen) { SaoPainter.ring(s, cx, cy, Math.min(w, h - foot) * (.4F + .03F * pulse), .7F, SaoPalette.alpha(accent, o * (.5F + .4F * pulse))); }
        int sparks = tier.equals("treasured") ? 3 : tier.equals("fine") ? 2 : 0;
        for (int i = 0; i < sparks; i++) {
            float ph = SaoPainter.pulse(now + i * 517L, 1300 + i * 210), ang = (float) (i * 2.1 + 0.7);
            float r = Math.min(w, h - foot) * .42F, sx = cx + (float) Math.cos(ang) * r, sy = cy + (float) Math.sin(ang) * r * .8F;
            SaoPainter.diamond(s, sx, sy, .8F + 1.6F * ph, SaoPalette.alpha(0xFFFFFFFF, o * ph * .95F));
            SaoPainter.diamond(s, sx, sy, .5F + .8F * ph, SaoPalette.alpha(accent, o * ph));
        }
        if (chosen) { s.fill(x, y + h - foot, x + w, y + h, SaoPalette.alpha(p.amber(), o)); }
        else { s.fill(x + 3, y + h - foot - .5F, x + w - 3, y + h - foot, SaoPalette.alpha(accent, o * .5F)); }
        SaoPainter.outline(s, x, y, w, h, .5F, SaoPalette.alpha(chosen || hover && enabled ? p.amber() : accent, o * (chosen ? 1 : hover ? .9F : .35F)));
        String fitted = SaoPainter.fit(s, label, w - 4); float tw = s.textWidth(fitted);
        s.text(fitted, Math.round(cx - tw / 2), Math.round(y + h - foot + 2), chosen ? p.onAmber() : SaoPalette.alpha(enabled ? p.ink() : p.muted(), o));
    }
    /** Where the caller puts the 2x chest sprite (16x16 origin before scaling), with the chosen card's bob. */
    public static float[] tierArt(float x, float y, float w, float h, boolean chosen, boolean hover, long now) {
        float lift = chosen ? 2 : hover ? 1 : 0, bob = chosen ? (float) Math.sin(now / 420.0) * .8F : 0;
        return new float[] {x + (w - 32) / 2F, y + 5 - lift + bob};
    }


    // ---- stage and tray ----
    /** Light stage behind the tier row: a soft band in the chosen tier's colour, a floor line and motes rising through it. */
    public static void stage(SaoSurface s, SaoPalette p, float x, float y, float w, float h, int accent, long now) {
        int bands = 10, cols = 20;
        for (int i = 0; i < bands; i++) {
            float t = i / (float) (bands - 1), a = (float) Math.sin(Math.PI * t);
            for (int j = 0; j < cols; j++) {
                float u = Math.abs((j + .5F) / cols * 2 - 1), fall = 1 - u * u;
                s.fill(x + w * j / cols, y + h * i / bands, x + w * (j + 1) / cols, y + h * (i + 1) / bands, SaoPalette.alpha(accent, (.03F + .14F * a * a) * fall));
            }
        }
        float floor = y + h - 3;
        for (int i = 0; i < 12; i++) { float t = Math.abs(i - 5.5F) / 6F; s.fill(x + w * i / 12F, floor, x + w * (i + 1) / 12F, floor + .75F, SaoPalette.alpha(accent, .7F * (1 - t))); }
        for (int i = 0; i < 9; i++) {
            float speed = 5200 + i * 430, k = ((now + i * 977L) % (long) speed) / speed, mx = x + w * ((i * .37F + .08F) % 1F), my = floor - k * (h - 6);
            SaoPainter.diamond(s, mx, my, 1.1F, SaoPalette.alpha(i % 3 == 0 ? 0xFFFFFFFF : accent, .75F * (float) Math.sin(Math.PI * k)));
        }
    }
    /** The tray the reward wells sit on: a slanted plate with a tier-coloured lip and etched ticks. */
    public static void tray(SaoSurface s, SaoPalette p, float x0, float y0, float x1, float y1, int accent) {
        float sl = 6; int plate = p.dark() ? 0x70101622 : 0x8CFFFFFF;
        s.poly(SaoPalette.alpha(0x1C000000, 1), x0 - sl + 1, y1 + 2, x1 + sl + 1, y1 + 2, x1 + 1, y0 + 2, x0 + 1, y0 + 2);
        s.poly(plate, x0 - sl, y1, x1 + sl, y1, x1, y0, x0, y0);
        s.fill(x0, y0, x1, y0 + 1, SaoPalette.alpha(accent, .85F));
        s.fill(x0 - sl, y1 - .75F, x1 + sl, y1, SaoPalette.alpha(accent, .45F));
        for (float tx = x0 + 4; tx < x1 - 2; tx += 8) { s.fill(tx, y1 - 3, tx + .5F, y1 - 1, SaoPalette.alpha(p.rule(), .5F)); }
    }

    // ---- wells ----
    /** A reward well that lights up: {@code k} 0 (dark ring) .. 1 (lit), with a pop ring as it turns on. */
    public static void well(SaoSurface s, SaoPalette p, float x, float y, float k, boolean hover, int accent) {
        float cx = x + 8, cy = y + 8;
        if (k <= 0) { SaoPainter.ring(s, cx, cy, 8.5F, .6F, p.wellRing()); return; }
        float pop = k < .6F ? ease(k / .6F) * 1.12F : 1.12F - .12F * ease((k - .6F) / .4F);
        if (hover) { SaoPainter.disk(s, cx, cy, 8.5F * pop, p.dark() ? 0xFF3A4660 : 0xFFF9F9F9); SaoPainter.ring(s, cx, cy, 8.5F * pop, 1, p.amber()); }
        else {
            SaoPainter.disk(s, cx, cy, 8.5F * pop, p.badge());
            SaoPainter.disk(s, cx, cy, 6.9F * pop, SaoPalette.alpha(0xFFF9F9F9, p.dark() ? .10F : .15F));
            SaoPainter.ring(s, cx, cy, 8.5F * pop, .7F, SaoPalette.alpha(accent, .6F));
        }
        if (k < 1) { SaoPainter.ring(s, cx, cy, 8.5F + 7 * k, 1.2F * (1 - k) + .2F, SaoPalette.alpha(accent, 1 - k)); }
    }
    /** Lit share of well {@code index} {@code age} ms after its run started (45 ms apart, 260 ms each). */
    public static float wellLight(int index, long age) { return Math.max(0, Math.min(1, (age - 120 - index * 45L) / 260F)); }

    // ---- chips ----
    public enum Chip { COST, XP, KOL }
    /** Cost, XP and Kol as a centred row of game chips (the old " · " line). */
    public static void summary(SaoSurface s, SaoPalette p, List<String> chips, List<Chip> kinds, float cx, float y, float o) {
        float total = -5; for (String c : chips) { total += chipWidth(s, c) + 5; }
        float x = Math.round(cx - total / 2);
        for (int i = 0; i < chips.size(); i++) { x += chip(s, p, x, y, chips.get(i), kinds.get(Math.min(i, kinds.size() - 1)), o) + 5; }
    }
    public static float chipWidth(SaoSurface s, String label) { return s.textWidth(label) + 26; }
    /** A slanted game chip: icon badge (coin / EXP arrow), label, accent underline. Returns its width. */
    public static float chip(SaoSurface s, SaoPalette p, float x, float y, String label, Chip kind, float o) {
        float w = chipWidth(s, label), h = 14, sl = 3; int accent = kind == Chip.XP ? 0xFF74C818 : 0xFFF4B731;
        int plate = p.dark() ? 0xE0161C28 : 0xF0FFFFFF;
        s.poly(SaoPalette.alpha(0x26000000, o), x + sl + 1, y + 1.5F, x + w + 1, y + 1.5F, x + w - sl + 1, y + h + 1.5F, x + 1, y + h + 1.5F);
        s.poly(SaoPalette.alpha(plate, o), x + sl, y, x + w, y, x + w - sl, y + h, x, y + h);
        s.poly(SaoPalette.alpha(accent, o), x + sl, y, x + sl + 2, y, x + 2, y + h, x, y + h);
        s.fill(x + 2, y + h - .75F, x + w - sl, y + h, SaoPalette.alpha(accent, o * .8F));
        float ix = x + 11, iy = y + h / 2;
        SaoPainter.disk(s, ix, iy, 4.6F, SaoPalette.alpha(accent, o));
        if (kind == Chip.XP) {
            s.poly(SaoPalette.alpha(0xFFFFFFFF, o), ix, iy - 3, ix + 2.6F, iy + .2F, ix - 2.6F, iy + .2F);
            s.fill(ix - 1, iy + .2F, ix + 1, iy + 2.6F, SaoPalette.alpha(0xFFFFFFFF, o));
        } else {
            SaoPainter.ring(s, ix, iy, 3.2F, .8F, SaoPalette.alpha(0xFFFFFFFF, o * .9F));
            s.fill(ix - .5F, iy - 1.6F, ix + .5F, iy + 1.6F, SaoPalette.alpha(0xFFFFFFFF, o * .9F));
        }
        s.text(label, x + 18, y + 3, SaoPalette.alpha(p.dark() ? 0xFFEEF2F7 : p.ink(), Math.max(.03F, o)));
        return w;
    }

    /** The screen's notice lines in the footer; a spinner runs beside them while a request is in flight. */
    public static void notice(SaoSurface s, SaoPalette p, List<String> lines, float cx, float y, boolean pending, long now) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i); float w = s.textWidth(line), x = Math.round(cx - w / 2);
            s.text(line, x, y + i * 10, p.text(0xE7CA80));
            if (i == 0 && pending) { SaoPainter.spinner(s, p.amber(), x - 8, y + 3.5F, 3, now); }
        }
    }
    /** The armed claim row (second press opens): a breathing amber halo. */
    public static void confirmHalo(SaoSurface s, SaoPalette p, float x, float y, float w, float h, long now) {
        float t = SaoPainter.pulse(now, 1000), d = 1 + t * 1.5F;
        SaoPainter.outline(s, x - d, y - d, w + 2 * d, h + 2 * d, .75F, SaoPalette.alpha(p.amber(), .8F - .55F * t));
    }

    // ---- maths ----
    public static float ease(float t) { t = Math.max(0, Math.min(1, t)); return 1 - (1 - t) * (1 - t) * (1 - t); }
    public static int hsv(float h, float s, float v) {
        h = (h % 1 + 1) % 1 * 6; int i = (int) h; float f = h - i, p = v * (1 - s), q = v * (1 - s * f), t = v * (1 - s * (1 - f));
        float r, g, b;
        switch (i) { case 0 -> { r = v; g = t; b = p; } case 1 -> { r = q; g = v; b = p; } case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; } case 4 -> { r = t; g = p; b = v; } default -> { r = v; g = p; b = q; } }
        return 0xFF000000 | Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
    }
}
