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
    /** The claim window's drawn height for its notice line count: trimmed with none, 10 short with one, full with two. */
    public static int claimWindowHeight(int panelHeight, int noticeLines) { return panelHeight - (noticeLines <= 0 ? TRIM : noticeLines == 1 ? 10 : 0); }
    public static final int HOLO = 0xFF7FE3F5;

    /** Tier glow colours. */
    public static int glow(String tier) {
        return switch (tier) { case "common" -> SaoPalette.TIER_COMMON; case "fine" -> SaoPalette.TIER_FINE;
            case "treasured" -> SaoPalette.TIER_TREASURED; case "crimson" -> SaoPalette.TIER_CRIMSON;
            case "azure" -> SaoPalette.TIER_AZURE; default -> 0xFF9AA4B4; };
    }
    /** Lines and rims in the tier colour: the glow itself on Dark, a darker shade of it on Light so steel grey and silver still read. */
    public static int ink(String tier, SaoPalette p) {
        if (p.dark()) { return glow(tier); }
        return SaoPalette.contrastTo(glow(tier), p.body() & 0xFFFFFF, 4.6F) | 0xFF000000;
    }
    /** Lines in an arbitrary accent: as is on Dark, darkened on Light. */
    public static int ink(int accent, SaoPalette p) { return p.dark() ? accent : SaoPalette.mix(accent, 0xFF16202A, .45F); }

    // ---- window ----
    /** The sheet with a footer band from {@code footerTop}, holographic rim, corner brackets and the opening sweep ({@code age} since open). */
    public static void window(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float footerTop, long age, long now) {
        SaoPainter.window(s, p, x, y, w, h, HEADER, Math.max(0, y + h - footerTop));
        rim(s, x, y, w, h, now, 1);
        if (age < 900) { sweep(s, x, y + HEADER, w, Math.max(0, footerTop - y - HEADER), age / 900F, 0xFFFFFFFF, .42F); }
    }
    /** Cyan holographic hairline just outside the sheet plus corner brackets. */
    public static void rim(SaoSurface s, float x, float y, float w, float h, long now, float o) {
        int edge = SaoPalette.alpha(HOLO, .45F * o);
        s.fill(x, y - 1.25F, x + w, y - .5F, edge); s.fill(x, y + h + .5F, x + w, y + h + 1.25F, edge);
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
        int accent = glow(tier), line = ink(tier, p); o *= enabled || chosen ? 1 : .5F;
        float lift = chosen ? 2 : hover && enabled ? 1 : 0; y -= lift;
        float pulse = SaoPainter.pulse(now, 1800);
        for (int i = 1; i <= 4; i++) { s.fill(x + i * .3F, y + h + i * .6F - .6F, x + w - i * .3F, y + h + i * .6F + lift * .5F, SaoPalette.alpha(0x30000000, o * (1 - i / 5F))); }
        int halo = chosen ? 3 : 1;
        for (int i = 0; i < halo; i++) {
            float d = 1.5F + i * 2 + (chosen ? pulse * 1.2F : 0);
            SaoPainter.outline(s, x - d, y - d, w + 2 * d, h + 2 * d, 1, SaoPalette.alpha(line, o * (chosen ? .45F - i * .13F : .22F)));
        }
        int top = p.dark() ? 0xFF35405A : 0xFFFFFFFF, bottom = p.dark() ? 0xFF1B2232 : 0xFFDFE2E5;
        top = SaoPalette.mix(top, accent, .08F); bottom = SaoPalette.mix(bottom, accent, chosen ? .16F : .08F);
        for (int i = 0; i < 6; i++) { float t = i / 6F; s.fill(x, y + h * t, x + w, y + h * (t + 1 / 6F), SaoPalette.alpha(SaoPalette.mix(top, bottom, t), o)); }
        s.fill(x, y, x + w, y + .75F, SaoPalette.alpha(0xFFFFFFFF, o * (p.dark() ? .35F : .95F)));
        s.fill(x, y, x + w, y + 2.2F, SaoPalette.alpha(line, o));
        SaoPainter.diamond(s, x + w / 2, y + 2.2F, 3, SaoPalette.alpha(line, o)); SaoPainter.diamond(s, x + w / 2 - .6F, y + 1.6F, 1, SaoPalette.alpha(0xFFFFFFFF, o * .9F));
        float foot = 11, cx = x + w / 2, cy = y + 3 + (h - foot - 3) / 2F;
        SaoPainter.disk(s, cx, cy, Math.min(w, h - foot) * .38F, SaoPalette.alpha(accent, o * (chosen ? .2F + .12F * pulse : hover ? .16F : .1F)));
        if (chosen) { SaoPainter.ring(s, cx, cy, Math.min(w, h - foot) * (.4F + .03F * pulse), .7F, SaoPalette.alpha(line, o * (.5F + .4F * pulse))); }
        int sparks = tier.equals("treasured") ? 3 : tier.equals("fine") ? 2 : 0;
        for (int i = 0; i < sparks; i++) {
            float ph = SaoPainter.pulse(now + i * 517L, 1300 + i * 210), ang = (float) (i * 2.1 + 0.7);
            float r = Math.min(w, h - foot) * .42F, sx = cx + (float) Math.cos(ang) * r, sy = cy + (float) Math.sin(ang) * r * .8F;
            SaoPainter.diamond(s, sx, sy, .8F + 1.6F * ph, SaoPalette.alpha(0xFFFFFFFF, o * ph * .95F));
            SaoPainter.diamond(s, sx, sy, .5F + .8F * ph, SaoPalette.alpha(line, o * ph));
        }
        if (chosen) { s.fill(x, y + h - foot, x + w, y + h, SaoPalette.alpha(p.amber(), o)); }
        else { s.fill(x + 3, y + h - foot - .5F, x + w - 3, y + h - foot, SaoPalette.alpha(line, o * .5F)); }
        SaoPainter.outline(s, x, y, w, h, .5F, SaoPalette.alpha(chosen || hover && enabled ? p.amber() : line, o * (chosen ? 1 : hover ? .9F : .35F)));
        String fitted = SaoPainter.fit(s, label, w - 4); float tw = s.textWidth(fitted);
        float to = o >= 1 ? 1 : (o - .3F) / .7F; // text fades out first; near-zero alpha would draw opaque in the game
        if (to > .05F) { s.text(fitted, Math.round(cx - tw / 2), Math.round(y + h - foot + 2), SaoPalette.alpha(chosen ? p.onAmber() : enabled ? p.ink() : p.muted(), to)); }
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
    /** Rare finds: a warmer, brighter gold than the 珍藏 tier, with a dark amber rim on Light. */
    public static final int GOLD = 0xFFFF9C1A, GOLD_RIM = 0xFF8A3A00;
    /**
     * 长按打开宝箱 progress: a line running round the button clockwise from 12 o'clock, 2 units outside it, with a bright
     * head; a faint track shows the rest while it fills. {@code k} 0..1.
     */
    public static void holdRing(SaoSurface s, SaoPalette p, float x, float y, float w, float h, float k, String tier) {
        if (k <= .001F) { return; }
        float o = 2.5F, x0 = x - o, y0 = y - o, x1 = x + w + o, y1 = y + h + o, cx = x + w / 2, t = 1.5F;
        float[][] path = {{cx, y0, x1, y0}, {x1, y0, x1, y1}, {x1, y1, x0, y1}, {x0, y1, x0, y0}, {x0, y0, cx, y0}};
        float total = 0; for (float[] g : path) { total += Math.abs(g[2] - g[0]) + Math.abs(g[3] - g[1]); }
        int lit = tier.isEmpty() ? (p.dark() ? HOLO : 0xFF1FA6D6) : ink(tier, p), track = SaoPalette.alpha(lit, .22F * Math.min(1, k * 4));
        float left = total * k, hx = cx, hy = y0;
        for (float[] g : path) {
            float len = Math.abs(g[2] - g[0]) + Math.abs(g[3] - g[1]);
            segment(s, g[0], g[1], g[2], g[3], t, track);
            if (left > 0) {
                float f = Math.min(1, left / len), ex = g[0] + (g[2] - g[0]) * f, ey = g[1] + (g[3] - g[1]) * f;
                if (!p.dark()) { segment(s, g[0], g[1], ex, ey, t + 1.4F, SaoPalette.alpha(tier.isEmpty() ? 0xFF0B4F6E : SaoPalette.mix(glow(tier), 0xFF000000, .6F), .8F)); }
                segment(s, g[0], g[1], ex, ey, t, lit); hx = ex; hy = ey; left -= len;
            }
        }
        SaoPainter.disk(s, hx, hy, 3.2F, SaoPalette.alpha(lit, .35F)); SaoPainter.disk(s, hx, hy, 1.7F, 0xFFFFFFFF);
    }
    private static void segment(SaoSurface s, float ax, float ay, float bx, float by, float t, int c) {
        float h = t / 2; s.fill(Math.min(ax, bx) - h, Math.min(ay, by) - h, Math.max(ax, bx) + h, Math.max(ay, by) + h, c);
    }
    /** The chosen tier card charges while 长按打开宝箱 fills: a tier ring closing round its chest and a glow. */
    public static void tierCharge(SaoSurface s, SaoPalette p, float x, float y, float w, float h, String tier, float k, long now) {
        if (k <= .001F) { return; }
        int accent = glow(tier); float cx = x + w / 2, cy = y + 21, r = 19;
        for (int i = 0; i < 6; i++) { float q = 1 - i / 6F; SaoPainter.disk(s, cx, cy, r * q, SaoPalette.alpha(accent, .06F * k)); }
        int segs = 36, lit = Math.round(segs * k);
        for (int i = 0; i < lit; i++) {
            double a0 = -Math.PI / 2 + i * 2 * Math.PI / segs, a1 = a0 + 2 * Math.PI / segs * .75;
            float r0 = r, r1 = r + 1.4F;
            s.poly(SaoPalette.alpha(ink(tier, p), .95F), cx + (float) Math.cos(a0) * r0, cy + (float) Math.sin(a0) * r0, cx + (float) Math.cos(a1) * r0, cy + (float) Math.sin(a1) * r0,
                    cx + (float) Math.cos(a1) * r1, cy + (float) Math.sin(a1) * r1, cx + (float) Math.cos(a0) * r1, cy + (float) Math.sin(a0) * r1);
        }
        SaoPainter.outline(s, x - 1, y - 1, w + 2, h + 2, 1, SaoPalette.alpha(ink(tier, p), .6F * k));
    }
    /** The player's own balance, top right of the title bar: game chips, right-aligned at {@code right}. Empty entries are skipped. */
    public static void balance(SaoSurface s, SaoPalette p, float right, float y, List<String> labels, List<Chip> kinds) {
        float x = right;
        for (int i = labels.size() - 1; i >= 0; i--) { x -= chipWidth(s, labels.get(i)); chip(s, p, x, y, labels.get(i), kinds.get(i), 1); x -= 4; }
    }
    /** 跳过动画 tick: a 9-unit SAO box, cyan with a white check when on. */
    public static void tick(SaoSurface s, SaoPalette p, float x, float y, boolean on, boolean hover) {
        int edge = hover ? HOLO : p.dark() ? 0xFF5C7184 : 0xFF9AA8B4;
        s.fill(x, y, x + 9, y + 9, p.dark() ? 0xC0101624 : 0xE0FFFFFF);
        SaoPainter.outline(s, x, y, 9, 9, 1, on ? 0xFF1FA6D6 : edge);
        if (on) {
            s.fill(x + 1, y + 1, x + 8, y + 8, 0xFF1FA6D6);
            s.poly(0xFFFFFFFF, x + 1.8F, y + 4.6F, x + 3.0F, y + 3.4F, x + 4.0F, y + 4.6F, x + 4.0F, y + 6.8F);
            s.poly(0xFFFFFFFF, x + 4.0F, y + 4.6F, x + 6.6F, y + 1.9F, x + 7.6F, y + 3.0F, x + 4.0F, y + 6.8F);
        }
    }
    /** A rare find's well (its item only drops by chance): gold body tint, gold ring and an outer gold rim, kept wherever it shows. */
    public static void goldWell(SaoSurface s, SaoPalette p, float x, float y, float k, boolean hover) {
        well(s, p, x, y, k, hover, GOLD);
        if (k <= 0) { return; }
        float cx = x + 8, cy = y + 8, o = Math.min(1, k * 2);
        SaoPainter.disk(s, cx, cy, 8.4F, SaoPalette.alpha(GOLD, (p.dark() ? .30F : .38F) * o));
        if (!p.dark()) { SaoPainter.ring(s, cx, cy, 10.6F, 2.2F, SaoPalette.alpha(GOLD_RIM, .55F * o)); }
        SaoPainter.ring(s, cx, cy, 10.2F, 1.3F, SaoPalette.alpha(GOLD, o));
        SaoPainter.ring(s, cx, cy, 8.5F, .9F, SaoPalette.alpha(GOLD, o));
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
            s.text(line, x, y + i * 13, p.text(0xE7CA80));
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
}
