package cn.saodg.client.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The chest opening that plays after the server grants a 开启宝箱 claim. Beats, taken from the anime's boss-kill reward
 * (S01E02: white-cyan burst with rays, then the "◆ BONUS ITEM ◆" sheet with round item badges):
 * the other tier cards slide away, the chosen card grows to the centre and shakes while a ring in the tier colour charges
 * round it, bursts in tier light and splits apart; the window closes in to fit the result: the band "◆ tier ◆", the
 * opened chest emblem, the items flying one by one into their wells with a pop and their count, and the cost / XP / Kol
 * chips. Purely visual: it starts only once the grant has arrived and never sends anything. Item sprites are returned for
 * the caller to draw.
 */
public final class RewardOpening {
    private RewardOpening() {}

    public static final int OUT = 150, LIFT = 350, CHARGE = 900, SPLIT = 1000, ITEMS = 1200, FLY = 260, POP = 200, SUM = 300, FADE = 320;
    /** Window close-in: from the claim screen's height to the result's own height. */
    public static final int CLOSE_FROM = 60, CLOSE_TIME = 560;

    /** A tier card as it stood on the claim screen. */
    public record Card(String tier, String label, float x, float y, float w, float h) {}
    /**
     * Everything is in the chest window's own units. {@code card}: the chosen card; {@code others}: the cards that slide away;
     * {@code wells}: 16x16 item origins in the result (already laid out by {@link #compose}); {@code startHeight}: the window's
     * height when 确认领取 was pressed.
     */
    public record Spec(Card card, List<Card> others, float left, float top, float width, float startHeight,
                       List<float[]> wells, List<String> chips, List<RewardChestPaint.Chip> kinds, boolean reduced, List<float[]> fromWells) {
        public String tier() { return card.tier(); }
        public float cx() { return left + width / 2; }
        public float bandY() { return top + RewardChestPaint.HEADER + 6; }
        /** Emblem centre (and where the card charges and bursts). */
        public float cy() { return bandY() + 17 + 42; }
        float wellsBottom() { float b = -1; for (float[] w : wells) { b = Math.max(b, w[1] + 16); } return b; }
        public float chipY() { return wells.isEmpty() ? cy() + 42 : wellsBottom() + 12; }
        /** The result's window height: header, band, emblem, tray and chips, with a 12-unit margin. */
        public float finalHeight() { return (chips.isEmpty() ? (wells.isEmpty() ? cy() + 36 : wellsBottom() + 9) : chipY() + 14) + 12 - top; }
    }
    /** An item sprite: {@code item} is the reward index, -1 the chosen tier's chest, -2-k the k-th sliding card's chest. */
    public record Sprite(int item, float cx, float cy, float scale, boolean count) {}

    /** Builds the spec, moving the claim screen's wells (keeping their rows and columns) under the emblem. */
    public static Spec compose(Card card, List<Card> others, float left, float top, float width, float startHeight,
                               List<float[]> screenWells, List<String> chips, List<RewardChestPaint.Chip> kinds, boolean reduced) {
        float min = Float.MAX_VALUE; for (float[] w : screenWells) { min = Math.min(min, w[1]); }
        var probe = new Spec(card, others, left, top, width, startHeight, List.of(), chips, kinds, reduced, List.of());
        float dy = probe.cy() + 44 - min; var wells = new ArrayList<float[]>();
        for (float[] w : screenWells) { wells.add(new float[] {w[0], w[1] + dy}); }
        return new Spec(card, List.copyOf(others), left, top, width, startHeight, wells, chips, kinds, reduced, List.copyOf(screenWells));
    }

    public static int windowHeight(Spec spec, long t) {
        float k = spec.reduced() ? 1 : RewardChestPaint.ease((t - CLOSE_FROM) / (float) CLOSE_TIME);
        return Math.round(lerp(spec.startHeight(), spec.finalHeight(), k));
    }
    public static int stagger(int items) { return Math.max(30, Math.min(110, 650 / Math.max(1, items))); }
    public static long summaryAt(int items) { return ITEMS + (long) Math.max(0, items - 1) * stagger(items) + FLY + 60; }
    public static long end(Spec spec) { return spec.reduced() ? FADE : summaryAt(spec.wells().size()) + SUM; }

    public static List<Sprite> paint(SaoSurface s, SaoPalette p, Spec spec, long t, long now) {
        var sprites = new ArrayList<Sprite>(); int accent = RewardChestPaint.glow(spec.tier()); int n = spec.wells().size();
        if (spec.reduced()) { settled(s, p, spec, Math.min(1, t / (float) FADE), now, sprites); return sprites; }
        t = Math.min(t, end(spec));
        int tone = accent, rim = SaoPalette.mix(accent, 0xFF000000, .55F); boolean light = !p.dark();
        float bx = spec.left(), by = spec.top() + RewardChestPaint.HEADER, bw = spec.width(), bh = windowHeight(spec, t) - RewardChestPaint.HEADER;
        float cx = spec.cx(), cy = spec.cy();
        if (t < 260) { s.fill(bx, by, bx + bw, by + bh, SaoPalette.alpha(0xFFFFFFFF, (p.dark() ? .3F : .45F) * (1 - t / 260F))); }
        // Light: the pale panel dims in the tier hue while the chest charges and bursts, so the light has something to read against
        if (light && t > LIFT && t < CHARGE + 600) {
            float v = t < CHARGE ? RewardChestPaint.ease((t - LIFT) / (float) (CHARGE - LIFT)) : 1 - clamp((t - CHARGE - 200) / 400F);
            s.fill(bx, by, bx + bw, by + bh, SaoPalette.alpha(SaoPalette.mix(accent, 0xFF061424, .8F), .55F * v));
        }
        // ---- the other cards slide away ----
        if (t < OUT) {
            float e = RewardChestPaint.ease(t / (float) OUT), o = 1 - e; Card c = spec.card();
            for (int i = 0; i < spec.others().size(); i++) {
                Card k = spec.others().get(i); float dx = Math.signum(k.x() - c.x()) * 30 * e;
                RewardChestPaint.tierCard(s, p, k.x() + dx, k.y(), k.w(), k.h(), k.label(), k.tier(), false, false, true, now, o);
                float[] art = RewardChestPaint.tierArt(k.x() + dx, k.y(), k.w(), k.h(), false, false, now);
                if (o > .08F) { sprites.add(new Sprite(-2 - i, art[0] + 16, art[1] + 16, 2 * o, false)); } // item sprites cannot fade, so they shrink out
            }
            for (int i = 0; i < spec.fromWells().size(); i++) {
                float[] wl = spec.fromWells().get(i);
                SaoPainter.ring(s, wl[0] + 8, wl[1] + 8, 8.5F, .6F, SaoPalette.alpha(p.wellRing(), o));
                if (o > .08F) { sprites.add(new Sprite(i, wl[0] + 8, wl[1] + 8, o, false)); }
            }
        }
        // ---- the chosen card: grow to the centre, charge, split ----
        Card c = spec.card();
        float lift = RewardChestPaint.ease(t / (float) LIFT), k = clamp((t - LIFT) / (float) (CHARGE - LIFT));
        float sc = 1 + .6F * lift, w = c.w() * sc, h = c.h() * sc;
        float ccx = lerp(c.x() + c.w() / 2, cx, lift), ccy = lerp(c.y() + c.h() / 2, cy, lift);
        float shake = (float) Math.pow(k, 1.4) * (t < SPLIT ? 1 : 0);
        ccx += (float) Math.sin(t / 14.0) * 2.4F * shake; ccy += (float) Math.cos(t / 11.0) * 1.2F * shake;
        if (t < SPLIT + 40) {
            float o = t < SPLIT ? 1 : 1 - (t - SPLIT) / 40F;
            if (k > 0) {
                glow(s, ccx, ccy, Math.max(w, h) * .6F, accent, (p.dark() ? .2F : .45F) * k * o);
                float r = Math.max(w, h) * .62F; int segs = 48, lit = Math.round(segs * k);
                for (int i = 0; i < lit; i++) {
                    double a0 = -Math.PI / 2 + i * 2 * Math.PI / segs, a1 = a0 + 2 * Math.PI / segs * .8;
                    float r0 = r, r1 = r + 1.8F;
                    if (light) { arc(s, SaoPalette.alpha(rim, .8F * o), ccx, ccy, a0, a1, r0 - .7F, r1 + .7F); }
                    s.poly(SaoPalette.alpha(tone, .95F * o), ccx + (float) Math.cos(a0) * r0, ccy + (float) Math.sin(a0) * r0, ccx + (float) Math.cos(a1) * r0, ccy + (float) Math.sin(a1) * r0,
                            ccx + (float) Math.cos(a1) * r1, ccy + (float) Math.sin(a1) * r1, ccx + (float) Math.cos(a0) * r1, ccy + (float) Math.sin(a0) * r1);
                }
                for (int i = 0; i < 10; i++) {
                    double a = i * Math.PI / 5 + t / 260.0; float rr = r * (1.7F - .7F * ((t / 420F + i * .13F) % 1F));
                    SaoPainter.diamond(s, ccx + (float) Math.cos(a) * rr, ccy + (float) Math.sin(a) * rr * .5F, 1.8F, SaoPalette.alpha(tone, k * .9F * o));
                }
            }
            RewardChestPaint.tierCard(s, p, ccx - w / 2, ccy - h / 2, w, h, c.label(), c.tier(), true, false, true, now, o);
            if (t < 1080) {
                float pump = 1 + .22F * k + (t > CHARGE ? .5F * (t - CHARGE) / 180F : 0);
                sprites.add(new Sprite(-1, ccx, ccy - h / 2 + (h - 11 * sc) / 2F - 2, 2 * sc * pump * .82F, false));
            }
        }
        if (t >= SPLIT && t < SPLIT + 360) {
            // the card dissolves into light: a soft radial bloom, no straight edges
            float q = (t - SPLIT) / 360F;
            glow(s, cx, cy, 40 + 24 * RewardChestPaint.ease(q), tone, (p.dark() ? .35F : .6F) * (1 - q) * (1 - q));
        }
        // ---- burst: a brief white flash, then light in the tier colour ----
        if (t >= CHARGE - 30 && t < CHARGE + 420) {
            float f = clamp((t - CHARGE) / 420F), pre = clamp((t - CHARGE + 30) / 30F), ef = RewardChestPaint.ease(f);
            float peak = .5F, decay = 180;
            float flash = t < CHARGE ? pre * peak : peak * (1 - clamp((t - CHARGE) / decay));
            if (flash > 0) { s.fill(bx, by, bx + bw, by + bh, SaoPalette.alpha(0xFFFFFFFF, flash)); }
            glow(s, cx, cy, 24 + 40 * ef, tone, (1 - f) * (p.dark() ? .45F : .75F));
            for (int i = 0; i < 14; i++) {
                double a = i * Math.PI * 2 / 14 + t / 900.0; float len = 22 + 92 * ef, wid = 4.5F * (1 - f) + .6F;
                float ex = cx + (float) Math.cos(a) * len, ey = cy + (float) Math.sin(a) * len * .5F;
                float nx = (float) -Math.sin(a) * wid, ny = (float) Math.cos(a) * wid * .5F;
                int col = p.dark() ? (i % 2 == 0 ? accent : 0xFFFFFFFF) : (i % 2 == 0 ? tone : 0xFFFFFFFF); float a0 = p.dark() ? .85F : .95F;
                if (light) { float rx = (float) -Math.sin(a) * (wid + 1), ry = (float) Math.cos(a) * (wid + 1) * .5F;
                    s.poly(SaoPalette.alpha(rim, (1 - f) * .75F), cx + rx, cy + ry, ex + (float) Math.cos(a) * 1.5F, ey + (float) Math.sin(a) * .75F, cx - rx, cy - ry); }
                s.poly(SaoPalette.alpha(col, (1 - f) * a0), cx + nx, cy + ny, ex, ey, cx - nx, cy - ny);
            }
            glow(s, cx, cy, 12 + 40 * ef, 0xFFFFFFFF, (1 - f) * .95F);
            if (light) { SaoPainter.ring(s, cx, cy, 16.7F + 44 * ef, 2.8F * (1 - f) + 1.8F, SaoPalette.alpha(rim, (1 - f) * .8F)); }
            SaoPainter.ring(s, cx, cy, 16 + 44 * ef, 2.8F * (1 - f) + .4F, SaoPalette.alpha(tone, 1 - f));
        }
        // ---- result band, emblem, wells, flying items, chips ----
        float bandO = clamp((t - 1150) / 260F);
        if (bandO > 0) { band(s, p, spec, bandO, accent); }
        if (t > 1100 && n > 0) { tray(s, p, spec, accent); }
        float emblemO = clamp((t - 1150) / 300F);
        if (emblemO > 0) { emblem(s, p, spec, accent, emblemO, now, sprites); }
        int stagger = stagger(n);
        for (int i = 0; i < n; i++) {
            float[] wl = spec.wells().get(i); long start = ITEMS + (long) i * stagger, arrive = start + FLY;
            float ringO = clamp((t - 1100) / 200F);
            if (t < arrive) { if (ringO > 0) { SaoPainter.ring(s, wl[0] + 8, wl[1] + 8, 8.5F, .6F, SaoPalette.alpha(p.wellRing(), ringO)); } }
            else { RewardChestPaint.well(s, p, wl[0], wl[1], clamp((t - arrive) / (float) POP), false, accent); }
            if (t < start) { continue; }
            if (t < arrive) {
                float q = (t - start) / (float) FLY, e = RewardChestPaint.ease(q);
                float x = lerp(cx, wl[0] + 8, e), y = lerp(cy, wl[1] + 8, e) - 26 * (float) Math.sin(Math.PI * e);
                for (int j = 1; j <= 3; j++) {
                    float e2 = RewardChestPaint.ease(Math.max(0, q - j * .07F));
                    float tx = lerp(cx, wl[0] + 8, e2), ty = lerp(cy, wl[1] + 8, e2) - 26 * (float) Math.sin(Math.PI * e2);
                    SaoPainter.diamond(s, tx, ty, 2.2F - j * .45F, SaoPalette.alpha(tone, .8F - j * .2F));
                }
                sprites.add(new Sprite(i, x, y, .55F + .55F * e, false));
            } else {
                float pop = clamp((t - arrive) / (float) POP);
                sprites.add(new Sprite(i, wl[0] + 8, wl[1] + 8, 1 + .28F * (float) Math.sin(Math.PI * pop), pop >= .5F));
            }
        }
        float sumO = clamp((t - summaryAt(n)) / (float) SUM);
        if (sumO > 0) { RewardChestPaint.summary(s, p, spec.chips(), spec.kinds(), cx, spec.chipY() + 5 * (1 - sumO), sumO); }
        return sprites;
    }

    /** The finished result (also the whole of it under reduced motion, faded in by {@code o}). */
    static void settled(SaoSurface s, SaoPalette p, Spec spec, float o, long now, List<Sprite> sprites) {
        int accent = RewardChestPaint.glow(spec.tier());
        band(s, p, spec, o, accent);
        if (spec.wells().size() > 0) { tray(s, p, spec, accent); }
        if (o > 0) { emblem(s, p, spec, accent, o, now, sprites); }
        for (int i = 0; i < spec.wells().size(); i++) {
            float[] wl = spec.wells().get(i);
            if (o < 1) { SaoPainter.ring(s, wl[0] + 8, wl[1] + 8, 8.5F, .6F, SaoPalette.alpha(p.wellRing(), o)); }
            if (o >= .5F) { RewardChestPaint.well(s, p, wl[0], wl[1], 1, false, accent); sprites.add(new Sprite(i, wl[0] + 8, wl[1] + 8, 1, true)); }
        }
        RewardChestPaint.summary(s, p, spec.chips(), spec.kinds(), spec.cx(), spec.chipY(), o);
    }

    /** The opened chest at the centre: tier glow, a ring and a slowly turning dashed ring, the chest sprite bobbing in it. */
    static void emblem(SaoSurface s, SaoPalette p, Spec spec, int accent, float o, long now, List<Sprite> sprites) {
        float cx = spec.cx(), cy = spec.cy(), pulse = SaoPainter.pulse(now, 1800);
        SaoPainter.disk(s, cx, cy, 21, SaoPalette.alpha(accent, o * (.16F + .08F * pulse)));
        SaoPainter.ring(s, cx, cy, 21, .9F, SaoPalette.alpha(accent, o * .8F));
        for (int i = 0; i < 16; i++) {
            if (i % 2 == 1) { continue; }
            double a0 = i * Math.PI / 8 + now / 2600.0, a1 = a0 + Math.PI / 8 * .8; float r0 = 26.5F, r1 = 27.6F;
            s.poly(SaoPalette.alpha(accent, o * .55F), cx + (float) Math.cos(a0) * r0, cy + (float) Math.sin(a0) * r0, cx + (float) Math.cos(a1) * r0, cy + (float) Math.sin(a1) * r0,
                    cx + (float) Math.cos(a1) * r1, cy + (float) Math.sin(a1) * r1, cx + (float) Math.cos(a0) * r1, cy + (float) Math.sin(a0) * r1);
        }
        for (int i = 0; i < 4; i++) { double a = i * Math.PI / 2; SaoPainter.diamond(s, cx + (float) Math.cos(a) * 32, cy + (float) Math.sin(a) * 32, 1.8F, SaoPalette.alpha(accent, o)); }
        sprites.add(new Sprite(-1, cx, cy + (float) Math.sin(now / 420.0) * .8F, 2.1F * (.75F + .25F * o), false));
    }

    /** "◆ 精良档 ◆" result band (the anime's ◆ BONUS ITEM ◆ sheet header) under the title. */
    static void band(SaoSurface s, SaoPalette p, Spec spec, float o, int accent) {
        String label = spec.card().label(); float w = Math.max(150, s.textWidth(label) + 60), h = 17, x = spec.cx() - w / 2, y = spec.bandY() + 5 * (1 - o);
        s.fill(x - 1, y + 1, x + w + 1, y + h + 2, SaoPalette.alpha(0x22000000, o));
        s.fill(x, y, x + w, y + h, SaoPalette.alpha(p.band(), o));
        s.fill(x, y, x + w, y + .75F, SaoPalette.alpha(0xFFFFFFFF, o * (p.dark() ? .3F : 1)));
        s.fill(x, y + h - 1.5F, x + w, y + h, SaoPalette.alpha(accent, o));
        float tw = s.textWidth(label);
        SaoPainter.diamond(s, spec.cx() - tw / 2 - 9, y + 8, 3, SaoPalette.alpha(accent, o)); SaoPainter.diamond(s, spec.cx() + tw / 2 + 9, y + 8, 3, SaoPalette.alpha(accent, o));
        s.text(label, Math.round(spec.cx() - tw / 2), Math.round(y + 4.5F), SaoPalette.alpha(p.title(), Math.max(.03F, o)));
    }

    static void tray(SaoSurface s, SaoPalette p, Spec spec, int accent) {
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (float[] w : spec.wells()) { x0 = Math.min(x0, w[0] - 5); y0 = Math.min(y0, w[1] - 5); x1 = Math.max(x1, w[0] + 21); y1 = Math.max(y1, w[1] + 21); }
        RewardChestPaint.tray(s, p, x0 - 4, y0 + 1, x1 + 4, y1 - 1, accent);
    }
    /** Soft radial light: stacked faint disks, so it fades to nothing at its rim. {@code a} is the centre's opacity. */
    static void glow(SaoSurface s, float x, float y, float r, int color, float a) {
        if (a <= .004F || r <= 0) { return; } int n = 20;
        for (int i = 0; i < n; i++) { float k = 1 - i / (float) n; SaoPainter.disk(s, x, y, r * k, SaoPalette.alpha(color, a / n)); }
    }
    static void arc(SaoSurface s, int c, float x, float y, double a0, double a1, float r0, float r1) {
        s.poly(c, x + (float) Math.cos(a0) * r0, y + (float) Math.sin(a0) * r0, x + (float) Math.cos(a1) * r0, y + (float) Math.sin(a1) * r0,
                x + (float) Math.cos(a1) * r1, y + (float) Math.sin(a1) * r1, x + (float) Math.cos(a0) * r1, y + (float) Math.sin(a0) * r1);
    }
    static float clamp(float v) { return Math.max(0, Math.min(1, v)); }
    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
