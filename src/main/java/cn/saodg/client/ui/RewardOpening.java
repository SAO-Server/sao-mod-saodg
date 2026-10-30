package cn.saodg.client.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The chest opening that plays after the server grants a 开启宝箱 claim. Beats, taken from the anime's boss-kill reward
 * (S01E02: white-cyan burst with rays, prismatic wash, then the "◆ BONUS ITEM ◆" sheet with round item badges):
 * the chosen tier card lifts to the centre, shakes while a ring in the tier colour charges round it, bursts in white and
 * tier light, splits apart; the result band "◆ tier ◆" settles where the tabs were, the items fly out one by one into
 * their wells with a pop and their count, and the cost / XP / Kol chips rise in. Purely visual: it starts only once the
 * grant has arrived and never sends anything. Item sprites are returned for the caller to draw.
 */
public final class RewardOpening {
    private RewardOpening() {}

    /** Footer band under the result (holds the ▼). */
    public static final int FOOTER = 20;
    public static final int LIFT = 350, CHARGE = 900, SPLIT = 1000, ITEMS = 1200, FLY = 260, POP = 200, SUM = 300, FADE = 320;

    /** Everything is in the chest window's own units. {@code wells}: 16x16 item origins; {@code body}: x, y, w, h of the body. */
    public record Spec(String tier, String label, float cardX, float cardY, float cardW, float cardH, float cx, float cy,
                       float[] body, float bandY, List<float[]> wells, List<String> chips, List<RewardChestPaint.Chip> kinds,
                       float chipY, float cueY, boolean reduced) {}
    /** An item sprite: {@code item} is the reward index, -1 for the tier's chest; centre and scale; whether its count shows. */
    public record Sprite(int item, float cx, float cy, float scale, boolean count) {}

    /** The window closes up from its pending height (claim row and notice) to the result's short footer in 300 ms. */
    public static int windowHeight(int panelHeight, long t, boolean reduced) {
        float k = reduced ? 1 : RewardChestPaint.ease(t / 300F); return Math.round(panelHeight - 10 - (66 - FOOTER - 10) * k);
    }
    public static int stagger(int items) { return Math.max(30, Math.min(110, 650 / Math.max(1, items))); }
    public static long summaryAt(int items) { return ITEMS + (long) Math.max(0, items - 1) * stagger(items) + FLY + 60; }
    public static long end(Spec spec) { return spec.reduced() ? FADE : summaryAt(spec.wells().size()) + SUM; }

    public static List<Sprite> paint(SaoSurface s, SaoPalette p, Spec spec, long t, long now) {
        var sprites = new ArrayList<Sprite>(); int accent = RewardChestPaint.glow(spec.tier()); int n = spec.wells().size();
        if (spec.reduced()) { settled(s, p, spec, Math.min(1, t / (float) FADE), now, sprites); return sprites; }
        t = Math.min(t, end(spec));
        float[] b = spec.body();
        if (t < 260) { s.fill(b[0], b[1], b[0] + b[2], b[1] + b[3], SaoPalette.alpha(0xFFFFFFFF, .45F * (1 - t / 260F))); }
        // ---- the card: lift, charge, split ----
        float lift = RewardChestPaint.ease(t / (float) LIFT), k = clamp((t - LIFT) / (float) (CHARGE - LIFT));
        float sc = 1 + .45F * lift, w = spec.cardW() * sc, h = spec.cardH() * sc;
        float ccx = lerp(spec.cardX() + spec.cardW() / 2, spec.cx(), lift), ccy = lerp(spec.cardY() + spec.cardH() / 2, spec.cy(), lift);
        float shake = (float) Math.pow(k, 1.4) * (t < SPLIT ? 1 : 0);
        ccx += (float) Math.sin(t / 14.0) * 2.4F * shake; ccy += (float) Math.cos(t / 11.0) * 1.2F * shake;
        if (t < SPLIT + 40) {
            float o = t < SPLIT ? 1 : 1 - (t - SPLIT) / 40F;
            if (k > 0) {
                float r = Math.max(w, h) * .64F; int segs = 48, lit = Math.round(segs * k);
                for (int i = 0; i < lit; i++) {
                    double a0 = -Math.PI / 2 + i * 2 * Math.PI / segs, a1 = a0 + 2 * Math.PI / segs * .8;
                    float r0 = r, r1 = r + 1.6F;
                    s.poly(SaoPalette.alpha(accent, .9F * o), ccx + (float) Math.cos(a0) * r0, ccy + (float) Math.sin(a0) * r0, ccx + (float) Math.cos(a1) * r0, ccy + (float) Math.sin(a1) * r0,
                            ccx + (float) Math.cos(a1) * r1, ccy + (float) Math.sin(a1) * r1, ccx + (float) Math.cos(a0) * r1, ccy + (float) Math.sin(a0) * r1);
                }
                for (int i = 0; i < 10; i++) {
                    double a = i * Math.PI / 5 + t / 260.0; float rr = r * (1.7F - .7F * ((t / 420F + i * .13F) % 1F));
                    SaoPainter.diamond(s, ccx + (float) Math.cos(a) * rr, ccy + (float) Math.sin(a) * rr * .7F, 1.6F, SaoPalette.alpha(accent, k * .85F * o));
                }
            }
            RewardChestPaint.tierCard(s, p, ccx - w / 2, ccy - h / 2 + 2, w, h, spec.label(), spec.tier(), true, false, true, now, o);
            if (t < 1080) {
                float pump = 1 + .22F * k + (t > CHARGE ? .5F * (t - CHARGE) / 180F : 0);
                sprites.add(new Sprite(-1, ccx, ccy - h / 2 + 2 + (h - 11 * sc) / 2F - 2, 2 * sc * pump * .82F, false));
            }
        }
        if (t >= SPLIT && t < SPLIT + 320) {
            float q = RewardChestPaint.ease((t - SPLIT) / 320F), o = 1 - q, half = w / 2;
            int fill = SaoPalette.mix(p.dark() ? 0xFF2E3850 : 0xFFF4F6F8, accent, .2F);
            s.fill(ccx - half - 46 * q, ccy - h / 2, ccx - 46 * q, ccy + h / 2, SaoPalette.alpha(fill, o));
            s.fill(ccx - 46 * q - .75F, ccy - h / 2, ccx - 46 * q, ccy + h / 2, SaoPalette.alpha(0xFFFFFFFF, o));
            s.fill(ccx + 46 * q, ccy - h / 2, ccx + half + 46 * q, ccy + h / 2, SaoPalette.alpha(fill, o));
            s.fill(ccx + 46 * q, ccy - h / 2, ccx + 46 * q + .75F, ccy + h / 2, SaoPalette.alpha(0xFFFFFFFF, o));
            s.fill(ccx - half - 46 * q, ccy - h / 2, ccx - 46 * q, ccy - h / 2 + 2.2F, SaoPalette.alpha(accent, o));
            s.fill(ccx + 46 * q, ccy - h / 2, ccx + half + 46 * q, ccy - h / 2 + 2.2F, SaoPalette.alpha(accent, o));
        }
        // ---- burst ----
        if (t >= CHARGE - 30 && t < CHARGE + 420) {
            float f = clamp((t - CHARGE) / 420F), pre = clamp((t - CHARGE + 30) / 30F);
            float flash = t < CHARGE ? pre * .6F : .6F * (1 - clamp((t - CHARGE) / 220F));
            s.fill(b[0], b[1], b[0] + b[2], b[1] + b[3], SaoPalette.alpha(0xFFFFFFFF, flash));
            for (int i = 0; i < 14; i++) {
                double a = i * Math.PI * 2 / 14 + t / 900.0; float len = 26 + 96 * RewardChestPaint.ease(f), wid = 4.5F * (1 - f) + .6F;
                float ex = spec.cx() + (float) Math.cos(a) * len, ey = spec.cy() + (float) Math.sin(a) * len * .7F;
                float nx = (float) -Math.sin(a) * wid, ny = (float) Math.cos(a) * wid;
                s.poly(SaoPalette.alpha(i % 2 == 0 ? accent : 0xFFFFFFFF, (1 - f) * .85F), spec.cx() + nx, spec.cy() + ny, ex, ey, spec.cx() - nx, spec.cy() - ny);
            }
            SaoPainter.disk(s, spec.cx(), spec.cy(), 8 + 58 * RewardChestPaint.ease(f), SaoPalette.alpha(0xFFFFFFFF, (1 - f) * .9F));
            SaoPainter.ring(s, spec.cx(), spec.cy(), 16 + 74 * RewardChestPaint.ease(f), 2.4F * (1 - f) + .3F, SaoPalette.alpha(accent, 1 - f));
        }
        RewardChestPaint.prism(s, b[0], b[1], b[2], b[3], (t - 950) / 800F, .2F);
        // ---- result band, wells, flying items, chips ----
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
                float x = lerp(spec.cx(), wl[0] + 8, e), y = lerp(spec.cy(), wl[1] + 8, e) - 30 * (float) Math.sin(Math.PI * e);
                for (int j = 1; j <= 3; j++) {
                    float e2 = RewardChestPaint.ease(Math.max(0, q - j * .07F));
                    float tx = lerp(spec.cx(), wl[0] + 8, e2), ty = lerp(spec.cy(), wl[1] + 8, e2) - 30 * (float) Math.sin(Math.PI * e2);
                    SaoPainter.diamond(s, tx, ty, 2.2F - j * .45F, SaoPalette.alpha(accent, .8F - j * .2F));
                }
                sprites.add(new Sprite(i, x, y, .55F + .55F * e, false));
            } else {
                float pop = clamp((t - arrive) / (float) POP);
                sprites.add(new Sprite(i, wl[0] + 8, wl[1] + 8, 1 + .28F * (float) Math.sin(Math.PI * pop), pop >= .5F));
            }
        }
        float sumO = clamp((t - summaryAt(n)) / (float) SUM);
        if (sumO > 0) { RewardChestPaint.summary(s, p, spec.chips(), spec.kinds(), spec.cx(), spec.chipY() + 6 * (1 - sumO), sumO); }
        if (t >= end(spec)) { cue(s, p, spec, now); }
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
        if (o >= 1) { cue(s, p, spec, now); }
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

    /** "◆ 精良档 ◆" result band (the anime's ◆ BONUS ITEM ◆ sheet header) where the tabs and cards were. */
    static void band(SaoSurface s, SaoPalette p, Spec spec, float o, int accent) {
        String label = spec.label(); float w = Math.max(150, s.textWidth(label) + 60), h = 17, x = spec.cx() - w / 2, y = spec.bandY() + 5 * (1 - o);
        s.fill(x - 1, y + 1, x + w + 1, y + h + 2, SaoPalette.alpha(0x22000000, o));
        s.fill(x, y, x + w, y + h, SaoPalette.alpha(p.band(), o));
        s.fill(x, y, x + w, y + .75F, SaoPalette.alpha(0xFFFFFFFF, o * (p.dark() ? .3F : 1)));
        s.fill(x, y + h - 1.5F, x + w, y + h, SaoPalette.alpha(accent, o));
        float tw = s.textWidth(label);
        SaoPainter.diamond(s, spec.cx() - tw / 2 - 9, y + 8, 3, SaoPalette.alpha(accent, o)); SaoPainter.diamond(s, spec.cx() + tw / 2 + 9, y + 8, 3, SaoPalette.alpha(accent, o));
        s.text(label, Math.round(spec.cx() - tw / 2), Math.round(y + 4.5F), SaoPalette.alpha(p.title(), Math.max(.03F, o)));
    }
    /** A small breathing ▼ under the result: a click or Esc goes on. */
    static void cue(SaoSurface s, SaoPalette p, Spec spec, long now) {
        float k = SaoPainter.pulse(now, 1100), y = spec.cueY() + 2 * k;
        s.poly(SaoPalette.alpha(p.amber(), .5F + .5F * k), spec.cx() - 4, y, spec.cx() + 4, y, spec.cx(), y + 4.5F);
    }

    static void tray(SaoSurface s, SaoPalette p, Spec spec, int accent) {
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (float[] w : spec.wells()) { x0 = Math.min(x0, w[0] - 5); y0 = Math.min(y0, w[1] - 5); x1 = Math.max(x1, w[0] + 21); y1 = Math.max(y1, w[1] + 21); }
        RewardChestPaint.tray(s, p, x0 - 4, y0 + 1, x1 + 4, y1 - 1, accent);
    }
    static float clamp(float v) { return Math.max(0, Math.min(1, v)); }
    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
