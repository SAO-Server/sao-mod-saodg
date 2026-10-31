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

    /** Rare finds (items that only drop by chance) fly in their normal turn but take about 1.3x a normal item's flight and pop. */
    public static final int RFLY = 338, RPOP = 260, GOLD = RewardChestPaint.GOLD, GOLD_RIM = RewardChestPaint.GOLD_RIM;
    /** The default opening runs this much longer than the quick one (跳过动画), stretched evenly, not paused. */
    public static final int LONGER = 1000;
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
                       List<float[]> wells, List<String> chips, List<RewardChestPaint.Chip> kinds, boolean reduced, List<float[]> fromWells, List<Boolean> rare, boolean quick, boolean staged, boolean again) {
        /** The same opening at today's quick timing (跳过动画 ticked) or the default, 1 s longer. */
        public Spec quick(boolean q) { return new Spec(card, others, left, top, width, startHeight, wells, chips, kinds, reduced, fromWells, rare, q, staged, again); }
        /**
         * Staged (选择, then 长按宝箱开启): the slide, lift and charge already played on the staged card under the player's hold,
         * so the opening's own clock starts at {@link #BURST}, the moment the hold completed.
         */
        public Spec staged(boolean v) { return new Spec(card, others, left, top, width, startHeight, wells, chips, kinds, reduced, fromWells, rare, quick, v, again); }
        /**
         * 长按再开一次: the next opening carries on from the finished result in a window of height {@code h} (no tier cards
         * in between): it starts at the burst, like a staged one, and keeps that height until it closes to its own.
         */
        public Spec again(float h) { return new Spec(card, others, left, top, width, h, wells, chips, kinds, reduced, fromWells, rare, quick, true, true); }
        public boolean rare(int i) { return i < rare.size() && rare.get(i); }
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
    /** Sprite code for the chosen tier's chest model with its lid open. */
    public static final int OPEN_CHEST = -100;
    /** An item sprite: {@code item} is the reward index, -1 the chosen tier's closed chest, {@link #OPEN_CHEST} the open one, -2-k the k-th sliding card's chest. */
    public record Sprite(int item, float cx, float cy, float scale, boolean count) {}

    /** Builds the spec, moving the claim screen's wells (keeping their rows and columns) under the emblem. */
    public static Spec compose(Card card, List<Card> others, float left, float top, float width, float startHeight,
                               List<float[]> screenWells, List<String> chips, List<RewardChestPaint.Chip> kinds, boolean reduced) {
        return compose(card, others, left, top, width, startHeight, screenWells, chips, kinds, reduced, List.of());
    }
    /** As above; {@code rare} flags the wells whose item only drops by chance (the payload's "rare"). */
    public static Spec compose(Card card, List<Card> others, float left, float top, float width, float startHeight,
                               List<float[]> screenWells, List<String> chips, List<RewardChestPaint.Chip> kinds, boolean reduced, List<Boolean> rare) {
        float min = Float.MAX_VALUE; for (float[] w : screenWells) { min = Math.min(min, w[1]); }
        var probe = new Spec(card, others, left, top, width, startHeight, List.of(), chips, kinds, reduced, List.of(), List.of(), false, false, false);
        float dy = probe.cy() + 44 - min; var wells = new ArrayList<float[]>();
        for (float[] w : screenWells) { wells.add(new float[] {w[0], w[1] + dy}); }
        return new Spec(card, List.copyOf(others), left, top, width, startHeight, wells, chips, kinds, reduced, List.copyOf(screenWells), List.copyOf(rare), false, false, false);
    }

    public static int windowHeight(Spec spec, long t) { return heightAt(spec, quickTime(spec, t)); }
    static int heightAt(Spec spec, long tq) {
        // staged: the window keeps its full height (返回 / 关闭 stay under the card) and closes in from the burst
        float k = spec.reduced() ? 1 : spec.staged() ? smooth((tq - BURST - FOOT_OUT) / (float) STAGED_CLOSE) // eased in and out: no sudden first step
                : RewardChestPaint.ease((tq - CLOSE_FROM) / (float) CLOSE_TIME);
        return Math.round(lerp(spec.startHeight(), spec.finalHeight(), k));
    }
    public static int stagger(int items) { return Math.max(30, Math.min(110, 650 / Math.max(1, items))); }
    public static long summaryAt(int items) { return ITEMS + (long) Math.max(0, items - 1) * stagger(items) + FLY + 60; }
    /** Launch time of item {@code i} on the quick clock: every item in its turn, rare finds included. */
    public static long launch(Spec spec, int i) { return ITEMS + (long) i * stagger(spec.wells().size()); }
    public static long flight(Spec spec, int i) { return spec.rare(i) ? RFLY : FLY; }
    static long pop(Spec spec, int i) { return spec.rare(i) ? RPOP : POP; }
    /** Summary chips after the last pop; a rare find's longer flight and pop push it only by what they overrun. */
    public static long summaryAt(Spec spec) {
        int n = spec.wells().size(); if (n == 0) { return summaryAt(0); }
        long last = 0; for (int i = 0; i < n; i++) { last = Math.max(last, launch(spec, i) + flight(spec, i) + pop(spec, i)); }
        return last - POP + 60;
    }
    static long quickEnd(Spec spec) { return summaryAt(spec) + SUM; }
    /** Default: the quick clock stretched evenly so the whole opening runs {@link #LONGER} ms longer. */
    static double stretch(Spec spec) { if (spec.quick()) { return 1; } long e = quickEnd(spec) - origin(spec); return (e + LONGER) / (double) e; }
    /**
     * Where the stretched part of the clock starts: 0, or for a staged opening (the hold already played the charge) the end of
     * its lead-in: the first {@link #LEAD_Q} quick ms after {@link #BURST} are slowed to {@link #LEAD_REAL} real ms, so the
     * burst and the white-out over the chest rise from nothing at the grant over several frames.
     */
    static long origin(Spec spec) { return spec.staged() ? BURST + LEAD_Q : 0; }
    static long lead(Spec spec) { return spec.staged() ? LEAD_REAL : 0; }
    /** Quick-clock time → real time since the grant. */
    static long real(Spec spec, long q) {
        if (spec.staged() && q < origin(spec)) { return Math.round((q - BURST) * LEAD_REAL / (double) LEAD_Q); }
        return lead(spec) + Math.round((q - origin(spec)) * stretch(spec));
    }
    /** Real time since the grant → the quick clock the beats are written on. */
    public static long quickTime(Spec spec, long t) {
        if (spec.reduced()) { return t; }
        if (spec.staged() && t < LEAD_REAL) { return BURST + Math.round(Math.max(0, t) * LEAD_Q / (double) LEAD_REAL); }
        return origin(spec) + Math.round((t - lead(spec)) / stretch(spec));
    }
    public static long end(Spec spec) { return spec.reduced() ? FADE : real(spec, quickEnd(spec)); }
    /** Real time the summary chips start (the balance chips count from there). */
    public static long summaryAtReal(Spec spec) { return spec.reduced() ? 0 : real(spec, summaryAt(spec)); }
    /** Real landing times of the rare finds (the screen plays its sound cue there). */
    public static List<Long> rareLandings(Spec spec) {
        var out = new ArrayList<Long>();
        for (int i = 0; i < spec.wells().size(); i++) { if (spec.rare(i)) { out.add(real(spec, launch(spec, i) + RFLY)); } }
        return out;
    }

    public static List<Sprite> paint(SaoSurface s, SaoPalette p, Spec spec, long t, long now) {
        var sprites = new ArrayList<Sprite>();
        if (spec.reduced()) { settled(s, p, spec, Math.min(1, t / (float) FADE), now, sprites); return sprites; }
        t = Math.min(quickTime(spec, t), quickEnd(spec));
        draw(s, p, spec, new Pose(t, t, -1, 0, false, false), now, sprites); return sprites;
    }

    /**
     * How a frame is posed. {@code t}: quick-clock time of the beats; {@code phase}: clock for the shake and turning sparks;
     * {@code ring}: the charge ring's fill (negative: follow the charge); {@code bob}: idle float of the staged card;
     * {@code still}: reduced motion, no shake; {@code back}: the staged card going back (返回), no white wash.
     */
    record Pose(long t, long phase, float ring, float bob, boolean still, boolean back) {}

    static void draw(SaoSurface s, SaoPalette p, Spec spec, Pose pose, long now, List<Sprite> sprites) {
        long t = pose.t(), ph = pose.phase(); int accent = RewardChestPaint.glow(spec.tier()); int n = spec.wells().size();
        int tone = accent, rim = SaoPalette.mix(accent, 0xFF000000, .55F); boolean light = !p.dark();
        float bx = spec.left(), by = spec.top() + RewardChestPaint.HEADER, bw = spec.width(), bh = heightAt(spec, t) - RewardChestPaint.HEADER;
        float cx = spec.cx(), cy = spec.cy();
        // every light behind the card and the burst is radial and soft-edged: no body-sized rectangles
        float rx = bw / 2 - 8, ry = Math.min(66, cy - by - 6);
        if (t < 260 && !pose.back()) { ellipse(s, cx, cy, rx, ry, 0xFFFFFFFF, (p.dark() ? .45F : .6F) * (1 - t / 260F)); }
        // Light: the pale panel dims in the tier hue while the chest charges and bursts, so the light has something to read against
        // held through the whole ray tail (as dark as Dark's panel until the spokes are gone), then released
        // released by drawing the soft layers inward, not by thinning them: thinner layers round off in steps and shift hue
        // 再开一次 comes from the result, not a charged card: the charge ring, sparks, glow and Light's dimming rise from 0 with the cover
        float rise = spec.again() ? smooth((t - BURST) / (float) LEAD_Q) : 1;
        if (light && t > LIFT && t < DIM_HOLD + DIM_OUT) {
            float v = t < CHARGE ? RewardChestPaint.ease((t - LIFT) / (float) (CHARGE - LIFT)) : 1, keep = 1 - RewardChestPaint.ease(clamp((t - DIM_HOLD) / (float) DIM_OUT));
            ellipse(s, cx, cy, rx, ry, SaoPalette.mix(accent, 0xFF061424, .8F), BROAD * v * rise, keep);
            // and right behind the chest it goes deep, a dark shade of the tier hue, so the white spokes and bloom pop as in Dark
            float d = t < CHARGE ? RewardChestPaint.ease(clamp((t - (CHARGE - 220)) / 220F)) : 1;
            ellipse(s, cx, cy, Math.min(rx, 92), Math.min(ry, 52), SaoPalette.mix(accent, 0xFF040A14, .82F), DEEP * d * rise, keep);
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
                if (spec.rare(i)) { goldRing(s, p, wl[0] + 8, wl[1] + 8, o); } else { SaoPainter.ring(s, wl[0] + 8, wl[1] + 8, 8.5F, .6F, SaoPalette.alpha(p.wellRing(), o)); }
                if (o > .08F) { sprites.add(new Sprite(i, wl[0] + 8, wl[1] + 8, o, false)); }
            }
        }
        // ---- the chosen card: grow to the centre, charge, split ----
        Card c = spec.card();
        float lift = RewardChestPaint.ease(t / (float) LIFT), k = clamp((t - LIFT) / (float) (CHARGE - LIFT));
        float sc = 1 + .6F * lift, w = c.w() * sc, h = c.h() * sc;
        float ccx = lerp(c.x() + c.w() / 2, cx, lift), ccy = lerp(c.y() + c.h() / 2, cy, lift);
        float shake = pose.still() ? 0 : (float) Math.pow(k, 1.4) * (t < SPLIT ? 1 : 0);
        ccx += (float) Math.sin(ph / 14.0) * 2.4F * shake; ccy += (float) Math.cos(ph / 11.0) * 1.2F * shake + pose.bob();
        if (t < 1080) {
            // the card dissolves inside the flash, so only the chest is left when its lid opens
            float o = 1, card = 1 - clamp((t - (CHARGE - 140)) / 110F); // gone before the flash starts
            o = t < SPLIT ? 1 : 1 - clamp((t - SPLIT) / 60F); // the charge ring holds into the burst
            o *= rise;
            if (k > 0) {
                glow(s, ccx, ccy, Math.max(w, h) * .6F, accent, (p.dark() ? .2F : .45F) * k * o);
                float r = Math.max(w, h) * .62F; int segs = 48, lit = (int) Math.floor(segs * (pose.ring() >= 0 ? pose.ring() : spec.staged() ? 1 : k)); // full only at a full fill; a staged opening starts from the full ring
                for (int i = 0; i < lit; i++) {
                    double a0 = -Math.PI / 2 + i * 2 * Math.PI / segs, a1 = a0 + 2 * Math.PI / segs * .8;
                    float r0 = r, r1 = r + 1.8F;
                    if (light) { arc(s, SaoPalette.alpha(rim, .8F * o), ccx, ccy, a0, a1, r0 - .7F, r1 + .7F); }
                    s.poly(SaoPalette.alpha(tone, .95F * o), ccx + (float) Math.cos(a0) * r0, ccy + (float) Math.sin(a0) * r0, ccx + (float) Math.cos(a1) * r0, ccy + (float) Math.sin(a1) * r0,
                            ccx + (float) Math.cos(a1) * r1, ccy + (float) Math.sin(a1) * r1, ccx + (float) Math.cos(a0) * r1, ccy + (float) Math.sin(a0) * r1);
                }
                for (int i = 0; i < 10; i++) {
                    double a = i * Math.PI / 5 + ph / 260.0; float rr = r * (1.7F - .7F * ((ph / 420F + i * .13F) % 1F));
                    SaoPainter.diamond(s, ccx + (float) Math.cos(a) * rr, ccy + (float) Math.sin(a) * rr * .5F, 1.8F, SaoPalette.alpha(tone, k * .9F * o));
                }
            }
            if (card > .01F) { RewardChestPaint.tierCard(s, p, ccx - w / 2, ccy - h / 2, w, h, c.label(), c.tier(), true, false, true, now, card); }

        }
        sprites.add(chest(spec, pose, now));
        if (t >= SPLIT && t < SPLIT + 360) {
            // the card dissolves into light: a soft radial bloom, no straight edges
            float q = (t - SPLIT) / 360F;
            glow(s, cx, cy, 40 + 24 * RewardChestPaint.ease(q), tone, (p.dark() ? .35F : .6F) * (1 - q) * (1 - q));
        }
        // ---- burst: a brief white flash, then light in the tier colour ----
        if (t >= CHARGE - 30 && t < CHARGE + 420) {
            float f = clamp((t - CHARGE) / 420F), ef = RewardChestPaint.ease(f);
            // staged: the burst rises from nothing at the grant (nothing of it shows while the request is pending)
            float in = spec.staged() ? smooth((t - BURST) / (float) LEAD_Q) : 1, g = (1 - f) * in;
            float peak = .5F, decay = 180;
            // the flash peaks on the lid swap
            float flash = t < SWAP ? clamp((t - (CHARGE - 30)) / (float) (SWAP - CHARGE + 30)) * peak : peak * (1 - clamp((t - SWAP) / decay));
            if (flash > 0) { ellipse(s, cx, cy, rx, ry, 0xFFFFFFFF, Math.min(1, flash * 1.5F)); }
            // the tier-hue glow is the same strength on both themes: stronger on Light it greyed out the white bloom over it
            glow(s, cx, cy, 24 + 40 * ef, tone, g * .45F);
            for (int i = 0; i < 14; i++) {
                double a = i * Math.PI * 2 / 14 + t / 900.0; float len = 22 + 92 * ef, wid = 4.5F * (1 - f) + .6F;
                float ex = cx + (float) Math.cos(a) * len, ey = cy + (float) Math.sin(a) * len * .5F;
                float nx = (float) -Math.sin(a) * wid, ny = (float) Math.cos(a) * wid * .5F;
                int col = i % 2 == 0 ? accent : 0xFFFFFFFF; float a0 = .95F;
                if (light) { float qx = (float) -Math.sin(a) * (wid + 1), qy = (float) Math.cos(a) * (wid + 1) * .5F;
                    s.poly(SaoPalette.alpha(rim, g * .75F), cx + qx, cy + qy, ex + (float) Math.cos(a) * 1.5F, ey + (float) Math.sin(a) * .75F, cx - qx, cy - qy); }
                s.poly(SaoPalette.alpha(col, g * a0), cx + nx, cy + ny, ex, ey, cx - nx, cy - ny);
            }
            glow(s, cx, cy, 12 + 40 * ef, 0xFFFFFFFF, g * (light ? 1.3F : .95F));
            if (light) { SaoPainter.ring(s, cx, cy, 16.7F + 44 * ef, 2.8F * (1 - f) + 1.8F, SaoPalette.alpha(rim, g * .8F)); }
            SaoPainter.ring(s, cx, cy, 16 + 44 * ef, 2.8F * (1 - f) + .4F, SaoPalette.alpha(tone, g));
        }
        // ---- result band, emblem, wells, flying items, chips ----
        float bandO = clamp((t - 1150) / 260F);
        if (bandO > 0) { band(s, p, spec, bandO, accent); }
        if (t > 1100 && n > 0) { tray(s, p, spec, accent); }
        float emblemO = clamp((t - 1150) / 300F);
        if (emblemO > 0) { emblem(s, p, spec, accent, emblemO, now, sprites); }
        for (int i = 0; i < n; i++) {
            float[] wl = spec.wells().get(i); boolean rare = spec.rare(i);
            long start = launch(spec, i), fly = flight(spec, i), arrive = start + fly, popTime = pop(spec, i);
            float ringO = clamp((t - 1100) / 200F), wx = wl[0] + 8, wy = wl[1] + 8;
            if (t < arrive) { if (ringO > 0) { if (rare) { goldRing(s, p, wx, wy, ringO); } else { SaoPainter.ring(s, wx, wy, 8.5F, .6F, SaoPalette.alpha(p.wellRing(), ringO)); } } }
            else if (rare) { RewardChestPaint.goldWell(s, p, wl[0], wl[1], clamp((t - arrive) / (float) popTime), false); }
            else { RewardChestPaint.well(s, p, wl[0], wl[1], clamp((t - arrive) / (float) popTime), false, RewardChestPaint.ink(spec.tier(), p)); }
            if (t < start) { continue; }
            int trail = rare ? GOLD : p.dark() ? tone : RewardChestPaint.ink(spec.tier(), p); float arc = rare ? 34 : 26;
            if (t < arrive) {
                float q = (t - start) / (float) fly, e = RewardChestPaint.ease(q);
                float x = lerp(cx, wx, e), y = lerp(cy, wy, e) - arc * (float) Math.sin(Math.PI * e);
                if (rare) { glow(s, x, y, 12, GOLD, .5F); }
                for (int j = 1; j <= (rare ? 5 : 3); j++) {
                    float e2 = RewardChestPaint.ease(Math.max(0, q - j * .07F));
                    float tx = lerp(cx, wx, e2), ty = lerp(cy, wy, e2) - arc * (float) Math.sin(Math.PI * e2);
                    SaoPainter.diamond(s, tx, ty, Math.max(.6F, (rare ? 2.8F : 2.2F) - j * .45F), SaoPalette.alpha(trail, Math.max(.15F, .8F - j * (rare ? .13F : .2F))));
                }
                sprites.add(new Sprite(i, x, y, rare ? .6F + .4F * e + .35F * (float) Math.sin(Math.PI * e) : .55F + .55F * e, false));
            } else {
                float pop = clamp((t - arrive) / (float) popTime);
                if (rare) { rareLand(s, p, wx, wy, pop); }
                sprites.add(new Sprite(i, wx, wy, 1 + (rare ? .4F : .28F) * (float) Math.sin(Math.PI * pop), pop >= .5F));
            }
        }
        float sumO = clamp((t - summaryAt(spec)) / (float) SUM);
        if (sumO > 0) { RewardChestPaint.summary(s, p, spec.chips(), spec.kinds(), cx, spec.chipY() + 5 * (1 - sumO), sumO); }
    }

    /**
     * Hold progress 0..1 → quick-clock time of the charge: the 1 s hold plays LIFT up to the last moment before the burst, the
     * whole charge. Full charge (and the pose held while the request is pending) stops one ms short, so no ray, ring or flash
     * of the burst shows before the grant.
     */
    public static long chargeTime(float charge) { return LIFT + Math.round(clamp(charge) * (BURST - 1 - LIFT)); }
    /**
     * Staged: the footer band and its 返回 / 关闭 fade out over the burst (they are not cut at the grant), then the window
     * closes in. {@code panelHeight}: the claim screen's panel height (buttons 60 units above its bottom, band from 66).
     */
    public static void footer(SaoSurface s, SaoPalette p, Spec spec, long t, int panelHeight, String back, String close) {
        if (!spec.staged() || spec.reduced()) { return; }
        long q = quickTime(spec, t); float o = 1 - smooth((q - BURST) / (float) FOOT_OUT); if (o <= 0) { return; }
        var f = faded(s, o); float x = spec.left(), y = spec.top(), wh = heightAt(spec, q), top = y + panelHeight - 66;
        if (y + wh > top) { f.fill(x, top, x + spec.width(), y + wh, p.band()); }
        SaoPainter.button(f, p, x + 46, y + panelHeight - 60, 140, 24, back, SaoPainter.Role.PRIMARY, false, false, false, false);
        SaoPainter.button(f, p, x + 198, y + panelHeight - 60, 76, 24, close, SaoPainter.Role.CLOSE, true, false, false, false);
    }
    /**
     * 长按再开一次 granted: the previous result (band, tray, wells, chips, emblem, its full hold ring) fades out over the
     * burst on the footer's curve instead of being cut, its items shrinking out (sprites cannot fade). Its open chest stays
     * until the white-out covers the new chest ({@link #priorChest}). Returns the previous result's sprites to draw.
     */
    public static List<Sprite> handover(SaoSurface s, SaoPalette p, Spec prev, Spec spec, long t, long now) { return handover(s, p, prev, spec, t, 1, now); }
    /** As above; {@code ring}: the old result's hold ring as it stood when the request left (1 after the 1 s hold, 0 after the click + 开启 confirm, which had none). */
    public static List<Sprite> handover(SaoSurface s, SaoPalette p, Spec prev, Spec spec, long t, float ring, long now) {
        var out = new ArrayList<Sprite>(); if (spec.reduced()) { return out; }
        float o = handoverAlpha(spec, t);
        if (o > 0) {
            var f = faded(s, o); var sp = new ArrayList<Sprite>(); settled(f, p, prev, 1, now, sp); reopen(f, p, prev, "", ring, now);
            for (var x : sp) { if (x.item() >= 0 && o > .08F) { out.add(new Sprite(x.item(), x.cx(), x.cy(), x.scale() * o, false)); } }
        }
        if (priorChest(spec, t)) { out.add(new Sprite(OPEN_CHEST, prev.cx(), prev.cy() + (float) Math.sin(now / 420.0) * .8F, EMBLEM_SCALE, false)); }
        return out;
    }
    /**
     * 跳过动画 on: 选择 sends at once and the opening goes straight into the flash. What the claim screen showed when the grant
     * came, so it fades out over the burst instead of being cut: {@code tabs} (offer tabs, {@code tab} the current one, or
     * none), {@code subtitle} (or null), the preview {@code section} label, the {@code select} / {@code close} buttons, the
     * {@code notice} lines, the {@code panelHeight}. The cards, wells and chips come from the spec.
     */
    public record Leaving(List<String> tabs, int tab, String subtitle, String section, String select, String close, List<String> notice, int panelHeight) {}
    /**
     * The claim screen fading out on the footer's curve while the flash rises: tabs, stage, tier cards (their chests shrink
     * out, sprites -1 / -2-k), preview wells and items (shrinking, count labels at {@link #handoverAlpha}), chips, footer
     * band, buttons and notice. Returns the sprites to draw. The opening's own chest stays hidden until the white-out covers
     * it ({@link #priorChest}).
     */
    public static List<Sprite> leave(SaoSurface s, SaoPalette p, Spec spec, Leaving l, long t, long now) {
        var out = new ArrayList<Sprite>(); if (spec.reduced()) { return out; }
        float o = handoverAlpha(spec, t); if (o <= 0) { return out; }
        var f = faded(s, o); float x = spec.left(), y = spec.top(), w = spec.width(), cx = spec.cx(); int ph = l.panelHeight(), accent = RewardChestPaint.glow(spec.tier());
        float wh = heightAt(spec, quickTime(spec, t)), ft = y + ph - 66;
        if (y + wh > ft) { f.fill(x, ft, x + w, y + wh, p.band()); }
        int n = l.tabs().size(), tw = 92;
        for (int i = 0; i < n; i++) { SaoPainter.button(f, p, x + (w - n * (tw + 8) + 8) / 2 + i * (tw + 8), y + 38, tw, 20, l.tabs().get(i), SaoPainter.Role.TAB, true, false, false, i == l.tab()); }
        if (l.subtitle() != null) { RewardChestPaint.subtitle(f, p, l.subtitle(), cx, y + 43); }
        RewardChestPaint.stage(f, p, x + 6, y + 62, w - 12, 66, accent, now);
        var cards = new ArrayList<Card>(spec.others()); cards.add(spec.card());
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i); boolean chosen = c == spec.card();
            RewardChestPaint.tierCard(f, p, c.x(), c.y(), c.w(), c.h(), c.label(), c.tier(), chosen, false, false, now, 1);
            float[] art = RewardChestPaint.tierArt(c.x(), c.y(), c.w(), c.h(), chosen, false, now);
            if (o > .08F) { out.add(new Sprite(chosen ? -1 : -2 - i, art[0] + 16, art[1] + 16, 2 * o, false)); }
        }
        if (!spec.fromWells().isEmpty()) {
            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
            for (float[] wl : spec.fromWells()) { x0 = Math.min(x0, wl[0] - 5); y0 = Math.min(y0, wl[1] - 5); x1 = Math.max(x1, wl[0] + 21); y1 = Math.max(y1, wl[1] + 21); }
            RewardChestPaint.tray(f, p, x0 - 4, y0 + 1, x1 + 4, y1 - 1, accent);
            for (int i = 0; i < spec.fromWells().size(); i++) {
                float[] wl = spec.fromWells().get(i);
                if (spec.rare(i)) { RewardChestPaint.goldWell(f, p, wl[0], wl[1], 1, false); } else { RewardChestPaint.well(f, p, wl[0], wl[1], 1, false, accent); }
                if (o > .08F) { out.add(new Sprite(i, wl[0] + 8, wl[1] + 8, o, false)); }
            }
        }
        RewardChestPaint.section(f, p, l.section(), x + 16, y + 128, w - 32);
        RewardChestPaint.summary(f, p, spec.chips(), spec.kinds(), cx, y + ph - 84, 1);
        SaoPainter.button(f, p, x + 46, y + ph - 60, 140, 24, l.select(), SaoPainter.Role.PRIMARY, false, false, false, false);
        SaoPainter.button(f, p, x + 198, y + ph - 60, 76, 24, l.close(), SaoPainter.Role.CLOSE, true, false, false, false);
        if (!l.notice().isEmpty()) { RewardChestPaint.notice(f, p, l.notice(), cx, y + ph - 30, false, now); }
        return out;
    }
    /** The old result's opacity at the 再开一次 handover; its items' count labels fade with it (the caller draws them at this alpha). */
    public static float handoverAlpha(Spec spec, long t) { return spec.reduced() ? 0 : 1 - smooth((quickTime(spec, t) - BURST) / (float) FOOT_OUT); }
    /** While true the previous result's open chest is drawn and the new opening's closed chest (sprite -1) is left out. */
    public static boolean priorChest(Spec spec, long t) {
        if (spec.reduced()) { return false; } long q = quickTime(spec, t); return q < SWAP && coverAlpha(spec, q) < .85F;
    }
    /** {@code s} with every mark's opacity scaled by {@code o}. */
    static SaoSurface faded(SaoSurface s, float o) {
        return new SaoSurface() {
            @Override public void fill(float x0, float y0, float x1, float y1, int argb) { s.fill(x0, y0, x1, y1, fade(argb)); }
            @Override public void poly(int argb, float... xy) { s.poly(fade(argb), xy); }
            // The game font draws alpha < 4 fully opaque, so text that has faded that far is left out rather than popping back.
            @Override public void text(String text, float x, float y, int argb) {
                int a = argb >>> 24; a = Math.round((a < 4 ? 255 : a) * o); if (a >= 4) { s.text(text, x, y, a << 24 | (argb & 0xFFFFFF)); }
            }
            @Override public int textWidth(String text) { return s.textWidth(text); }
            @Override public void item(String id, int x, int y) { s.item(id, x, y); }
            int fade(int argb) { return (Math.round((argb >>> 24) * o) << 24) | (argb & 0xFFFFFF); }
        };
    }
    static float smooth(float v) { v = clamp(v); return v * v * (3 - 2 * v); }
    /**
     * 选择 → the staged card: the other cards slide away and the chosen one lifts to the centre ({@code lift}: 0..LIFT ms,
     * run backwards for 返回), then waits there, floating gently, until the player holds it. {@code charge}: the hold's linear
     * progress, which plays the charge (pump, shake, darkening); {@code ring}: the ring's eased fill; {@code hint}, when not
     * null, is drawn under the card. Sends nothing; the opening proper takes over from {@link #BURST}.
     */
    public static List<Sprite> staged(SaoSurface s, SaoPalette p, Spec spec, long lift, boolean back, float charge, float ring, String hint, long phase, long now) {
        var sprites = new ArrayList<Sprite>();
        long l = Math.max(0, Math.min(LIFT, lift)), t = l >= LIFT ? chargeTime(charge) : l;
        float settled = clamp((l - (LIFT - 120)) / 120F) * (1 - clamp(charge * 3));
        float bob = spec.reduced() ? 0 : (float) Math.sin(now / 420.0) * 1.6F * settled;
        draw(s, p, spec, new Pose(t, phase, ring, bob, spec.reduced(), back), now, sprites);
        if (hint != null && l >= LIFT) {
            float[] box = lifted(spec); float tw = s.textWidth(hint), y = box[1] + box[3] + 7 + bob;
            int ink = RewardChestPaint.ink(spec.tier(), p);
            SaoPainter.diamond(s, spec.cx() - tw / 2 - 7, y + 4, 2, SaoPalette.alpha(ink, .9F));
            SaoPainter.diamond(s, spec.cx() + tw / 2 + 7, y + 4, 2, SaoPalette.alpha(ink, .9F));
            s.text(hint, Math.round(spec.cx() - tw / 2), Math.round(y), SaoPalette.alpha(p.title(), .6F + .3F * SaoPainter.pulse(now, 1400)));
        }
        return sprites;
    }
    /** The lifted card's box (x, y, w, h) where it waits for the hold. */
    public static float[] lifted(Spec spec) {
        Card c = spec.card(); float w = c.w() * 1.6F, h = c.h() * 1.6F; return new float[] {spec.cx() - w / 2, spec.cy() - h / 2, w, h};
    }
    /** Hit area for 长按宝箱开启: the lifted card, a few units generous. */
    public static boolean onLifted(Spec spec, double x, double y) {
        float[] b = lifted(spec); return x >= b[0] - 4 && x <= b[0] + b[2] + 4 && y >= b[1] - 4 && y <= b[1] + b[3] + 4;
    }

    /** The finished result (also the whole of it under reduced motion, faded in by {@code o}). */
    static void settled(SaoSurface s, SaoPalette p, Spec spec, float o, long now, List<Sprite> sprites) {
        int accent = RewardChestPaint.glow(spec.tier());
        band(s, p, spec, o, accent);
        if (spec.wells().size() > 0) { tray(s, p, spec, accent); }
        if (o > 0) { emblem(s, p, spec, accent, o, now, sprites); }
        sprites.add(new Sprite(OPEN_CHEST, spec.cx(), spec.cy() + (float) Math.sin(now / 420.0) * .8F, EMBLEM_SCALE, false));
        for (int i = 0; i < spec.wells().size(); i++) {
            float[] wl = spec.wells().get(i);
            if (o < 1) { if (spec.rare(i)) { goldRing(s, p, wl[0] + 8, wl[1] + 8, o); } else { SaoPainter.ring(s, wl[0] + 8, wl[1] + 8, 8.5F, .6F, SaoPalette.alpha(p.wellRing(), o)); } }
            if (o >= .5F) { if (spec.rare(i)) { RewardChestPaint.goldWell(s, p, wl[0], wl[1], 1, false); } else { RewardChestPaint.well(s, p, wl[0], wl[1], 1, false, accent); } sprites.add(new Sprite(i, wl[0] + 8, wl[1] + 8, 1, true)); }
        }
        RewardChestPaint.summary(s, p, spec.chips(), spec.kinds(), spec.cx(), spec.chipY(), o);
    }

    /** The opened chest at the centre: tier glow, a ring and a slowly turning dashed ring, the chest sprite bobbing in it. */
    static void emblem(SaoSurface s, SaoPalette p, Spec spec, int accent, float o, long now, List<Sprite> sprites) {
        int line = RewardChestPaint.ink(spec.tier(), p);
        float cx = spec.cx(), cy = spec.cy(), pulse = SaoPainter.pulse(now, 1800);
        SaoPainter.disk(s, cx, cy, 21, SaoPalette.alpha(accent, o * (.16F + .08F * pulse)));
        SaoPainter.ring(s, cx, cy, 21, .9F, SaoPalette.alpha(line, o * .85F));
        for (int i = 0; i < 16; i++) {
            if (i % 2 == 1) { continue; }
            double a0 = i * Math.PI / 8 + now / 2600.0, a1 = a0 + Math.PI / 8 * .8; float r0 = 26.5F, r1 = 27.6F;
            s.poly(SaoPalette.alpha(line, o * .6F), cx + (float) Math.cos(a0) * r0, cy + (float) Math.sin(a0) * r0, cx + (float) Math.cos(a1) * r0, cy + (float) Math.sin(a1) * r0,
                    cx + (float) Math.cos(a1) * r1, cy + (float) Math.sin(a1) * r1, cx + (float) Math.cos(a0) * r1, cy + (float) Math.sin(a0) * r1);
        }
        for (int i = 0; i < 4; i++) { double a = i * Math.PI / 2; SaoPainter.diamond(s, cx + (float) Math.cos(a) * 32, cy + (float) Math.sin(a) * 32, 1.8F, SaoPalette.alpha(line, o)); }

    }

    /**
     * 长按再开一次 (only while the server offers another open): a hold ring round the emblem, clockwise from 12 o'clock,
     * and the hint beside it. {@code k} is the hold's progress.
     */
    public static void reopen(SaoSurface s, SaoPalette p, Spec spec, String hint, float k, long now) {
        float cx = spec.cx(), cy = spec.cy(), r = 36; int accent = RewardChestPaint.glow(spec.tier());
        int lit = p.dark() ? RewardChestPaint.HOLO : 0xFF1FA6D6;
        SaoPainter.ring(s, cx, cy, r, 1, SaoPalette.alpha(lit, .18F + .12F * SaoPainter.pulse(now, 1400)));
        int segs = 60, on = (int) Math.floor(segs * k); // full only at a full (1 s) hold
        for (int i = 0; i < on; i++) {
            double a0 = -Math.PI / 2 + i * 2 * Math.PI / segs, a1 = a0 + 2 * Math.PI / segs * 1.02;
            if (!p.dark()) { arc(s, SaoPalette.alpha(0xFF0B4F6E, .55F), cx, cy, a0, a1, r - 1.6F, r + 1.6F); }
            arc(s, lit, cx, cy, a0, a1, r - .9F, r + .9F);
        }
        if (k > 0) { double a = -Math.PI / 2 + k * 2 * Math.PI; glow(s, cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, 5, 0xFFFFFFFF, .9F); glow(s, cx, cy, 30, accent, .25F * k); }
        float tw = s.textWidth(hint), hx = cx + r + 10, hy = cy - 4;
        SaoPainter.diamond(s, hx - 4, hy + 4, 2, SaoPalette.alpha(lit, .9F));
        s.text(hint, hx + 1, hy, SaoPalette.alpha(p.title(), .55F + .3F * SaoPainter.pulse(now, 1400)));
    }

    /** The 再开一次 confirm beside the result's chest: its box and its 开启 / 取消 buttons (x, y, w, h). */
    public record Confirm(float[] box, float[] ok, float[] cancel) {
        static boolean in(float[] r, double x, double y) { return x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3]; }
        public boolean onOk(double x, double y) { return in(ok, x, y); }
        public boolean onCancel(double x, double y) { return in(cancel, x, y); }
        public boolean inside(double x, double y) { return in(box, x, y); }
    }
    public static Confirm confirmBox(Spec spec) {
        float w = 104, h = 52, x = spec.cx() + 46, y = spec.cy() - h / 2, bw = 46, bh = 14, by = y + h - bh - 6;
        return new Confirm(new float[] {x, y, w, h}, new float[] {x + 5, by, bw, bh}, new float[] {x + w - 5 - bw, by, bw, bh});
    }
    /**
     * 跳过动画 on: clicking the result's chest shows this small confirm beside it instead of the long press: "◆ 再开一次", the
     * cost when known, 开启 / 取消. Paint only; {@link ReopenGate} holds the state.
     */
    public static void confirm(SaoSurface s, SaoPalette p, Spec spec, String title, String cost, String ok, String cancel, boolean okHover, boolean cancelHover, long now) {
        var c = confirmBox(spec); float[] b = c.box(); int ink = RewardChestPaint.ink(spec.tier(), p);
        SaoPainter.window(s, p, b[0], b[1], b[2], b[3], 0, 0);
        s.fill(b[0], b[1], b[0] + b[2], b[1] + 1, SaoPalette.alpha(ink, .9F));
        SaoPainter.diamond(s, b[0] + 8, b[1] + 10, 2, SaoPalette.alpha(ink, .95F));
        s.text(title, b[0] + 14, b[1] + 6, p.title());
        if (cost != null && !cost.isEmpty()) { s.text(cost, b[0] + 14, b[1] + 17, p.muted()); }
        float[] o = c.ok(), n = c.cancel();
        SaoPainter.button(s, p, o[0], o[1], o[2], o[3], ok, SaoPainter.Role.PRIMARY, true, okHover, false, false);
        SaoPainter.button(s, p, n[0], n[1], n[2], n[3], cancel, SaoPainter.Role.CLOSE, true, cancelHover, false, false);
    }

    /** "◆ 精良档 ◆" result band (the anime's ◆ BONUS ITEM ◆ sheet header) under the title. */
    static void band(SaoSurface s, SaoPalette p, Spec spec, float o, int accent) {
        accent = RewardChestPaint.ink(spec.tier(), p);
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
        RewardChestPaint.tray(s, p, x0 - 4, y0 + 1, x1 + 4, y1 - 1, RewardChestPaint.ink(spec.tier(), p));
    }
    /** Soft radial light: stacked faint disks, so it fades to nothing at its rim. {@code a} is the centre's opacity. */
    static void glow(SaoSurface s, float x, float y, float r, int color, float a) {
        if (a <= .004F || r <= 0) { return; } int n = 20;
        for (int i = 0; i < n; i++) { float k = 1 - i / (float) n; SaoPainter.disk(s, x, y, r * k, SaoPalette.alpha(color, a / n)); }
    }
    /** A rare find landing: white-gold flash, an expanding gold ring, then the gold rim that stays on its well. */
    static void rareLand(SaoSurface s, SaoPalette p, float x, float y, float q) {
        float e = RewardChestPaint.ease(q);
        glow(s, x, y, 22, GOLD, .7F * (1 - q));
        if (q < .3F) { glow(s, x, y, 12, 0xFFFFFFFF, .9F * (1 - q / .3F)); }
        float r = 10 + 20 * e, w = 2.4F * (1 - e) + .4F;
        if (!p.dark()) { SaoPainter.ring(s, x, y, r + .6F, w + 1.2F, SaoPalette.alpha(GOLD_RIM, .75F * (1 - q))); }
        SaoPainter.ring(s, x, y, r, w, SaoPalette.alpha(GOLD, 1 - q));
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4; float len = 6 + 16 * e, ri = 10 + 4 * e;
            float ax = (float) Math.cos(a), ay = (float) Math.sin(a), nx = -ay * 1.1F * (1 - e), ny = ax * 1.1F * (1 - e);
            s.poly(SaoPalette.alpha(GOLD, .9F * (1 - q)), x + ax * ri + nx, y + ay * ri + ny, x + ax * (ri + len), y + ay * (ri + len), x + ax * ri - nx, y + ay * ri - ny);
        }
    }
    /** A rare find's empty well: already gold, so the slot never goes neutral. */
    static void goldRing(SaoSurface s, SaoPalette p, float x, float y, float o) {
        if (!p.dark()) { SaoPainter.ring(s, x, y, 10.6F, 2.2F, SaoPalette.alpha(GOLD_RIM, .55F * o)); }
        SaoPainter.ring(s, x, y, 10.2F, 1.3F, SaoPalette.alpha(GOLD, o)); SaoPainter.ring(s, x, y, 8.5F, .9F, SaoPalette.alpha(GOLD, o));
    }
    /** The lid swaps to the _open model here, under the brightest part of the flash. */
    public static final int SWAP = CHARGE + 40, SETTLE = 1320; public static final float EMBLEM_SCALE = 2.1F;
    /** The burst's first frame (the flash starts to rise): where a completed staged hold hands over to the opening. */
    public static final int BURST = CHARGE - 30;
    /** Staged: the window closes in over this long once the footer has faded. */
    static final int STAGED_CLOSE = 420;
    /** Staged lead-in: the first LEAD_Q quick ms of the burst (up to the full white-out) play over LEAD_REAL real ms. */
    public static final int LEAD_Q = 35, LEAD_REAL = 120;
    /**
     * Staged: the footer band and buttons (and, for 再开一次, the old result) fade out over this many quick ms from the burst.
     * The first {@link #LEAD_Q} of them are the slowed lead-in, so in real time it is LEAD_REAL + (FOOT_OUT - LEAD_Q) x stretch:
     * 205 ms quick, about 250-300 ms on the default clock ({@link #footerReal}).
     */
    static final int FOOT_OUT = 120;
    /** Real ms the footer fade takes on this spec's clock. */
    static long footerReal(Spec spec) { return real(spec, BURST + FOOT_OUT); }
    /** 选择: the window eases from the claim screen's height {@code from} to the opening's start height over the lift (and back on 返回). */
    public static int stagedHeight(Spec spec, float from, long lift) {
        float k = spec.reduced() ? 1 : RewardChestPaint.ease(Math.max(0, Math.min(1, lift / (float) LIFT)));
        return Math.round(lerp(from, spec.startHeight(), k));
    }
    /**
     * The chosen tier's chest, one continuous sprite: on the lifted card (closed) until {@link #SWAP}, then open, gliding and
     * easing down from the card's size to the emblem's, never leaving the screen and never jumping.
     */
    static Sprite chest(Spec spec, long t, long now) { return chest(spec, new Pose(t, t, -1, 0, false, false), now); }
    static Sprite chest(Spec spec, Pose pose, long now) {
        long t = pose.t();
        if (t < SWAP) { float[] c = onCard(spec, pose); return new Sprite(-1, c[0], c[1], c[2], false); }
        float[] from = onCard(spec, new Pose(SWAP, pose.phase(), -1, 0, pose.still(), false)); float q = RewardChestPaint.ease(clamp((t - SWAP) / (float) (SETTLE - SWAP)));
        float bob = (float) Math.sin(now / 420.0) * .8F * q;
        return new Sprite(OPEN_CHEST, lerp(from[0], spec.cx(), q), lerp(from[1], spec.cy(), q) + bob, lerp(from[2], EMBLEM_SCALE, q), false);
    }
    /** How deep the Light theme's radial darkening behind the chest goes at the charge peak and burst (stacked-ellipse opacity). */
    static final float DEEP = 1.4F;
    /** The Light theme's broad dimming across the window behind the burst, so the outer spokes read as on Dark. */
    static final float BROAD = 1.05F;
    /** Light's darkening behind the burst stays full until the rays (CHARGE .. CHARGE + 420) have all but faded. */
    static final int DIM_HOLD = CHARGE + 420, DIM_OUT = 320;
    /** The white-out over the chest is full from {@code COVER_IN} ms before the lid swap to {@code COVER_OUT} ms after: the frame before, the swap frame and the one after at 30 fps. */
    static final int COVER_IN = 35, COVER_OUT = 70;
    /** Opacity of the white-out over the chest at quick-clock time {@code t}. */
    static float coverAlpha(Spec spec, long t) {
        // staged: from nothing at the grant, eased in over the slowed lead-in (several frames, no step)
        if (spec.staged() && t < SWAP - COVER_IN) { return .95F * smooth((t - BURST) / (float) LEAD_Q); }
        return coverAlpha(t);
    }
    static float coverAlpha(long t) {
        if (t < SWAP - COVER_IN - 40 || t > SWAP + COVER_OUT + 90) { return 0; }
        if (t < SWAP - COVER_IN) { return .95F * RewardChestPaint.ease((t - (SWAP - COVER_IN - 40)) / 40F); }
        if (t <= SWAP + COVER_OUT) { return .95F; }
        return .95F * (1 - RewardChestPaint.ease((t - SWAP - COVER_OUT) / 90F));
    }
    /**
     * Drawn after the sprites: the flash's white-out laid over the chest itself (a solid disc covering its bounds with a soft rim),
     * so the closed model turns into the open one unseen. {@code t}: real time, as for {@link #paint}.
     */
    public static void over(SaoSurface s, SaoPalette p, Spec spec, long t, long now) {
        if (spec.reduced()) { return; }
        long q = Math.min(quickTime(spec, t), quickEnd(spec)); float a = coverAlpha(spec, q); if (a <= 0) { return; }
        Sprite c = chest(spec, q, now); float r = 13 * c.scale() + 4; int m = 48; float[] pts = new float[m * 2];
        for (int j = 0; j < m; j++) { double ang = j * 2 * Math.PI / m; pts[2 * j] = c.cx() + (float) Math.cos(ang) * r; pts[2 * j + 1] = c.cy() + (float) Math.sin(ang) * r; }
        s.poly(SaoPalette.alpha(0xFFFFFFFF, a), pts);
        // soft rim: rings of falling opacity out to 1.7 r, never past the window's top edge
        float out = Math.min(r * 1.7F, c.cy() - spec.top() - .5F); if (out <= r) { return; }
        for (int i = 1; i <= 12; i++) {
            float r0 = r + (out - r) * (i - 1) / 12, r1 = r + (out - r) * i / 12; int col = SaoPalette.alpha(0xFFFFFFFF, a * (1 - i / 13F) * .5F);
            for (int j = 0; j < m; j++) { double a0 = j * 2 * Math.PI / m, a1 = (j + 1) * 2 * Math.PI / m; arc(s, col, c.cx(), c.cy(), a0, a1, r0, r1); }
        }
    }
    /** Where the chest sits on the lifting, shaking, pumping card: centre and scale. */
    static float[] onCard(Spec spec, long t) { return onCard(spec, new Pose(t, t, -1, 0, false, false)); }
    static float[] onCard(Spec spec, Pose pose) {
        long t = pose.t(), ph = pose.phase(); Card c = spec.card(); float cx = spec.cx(), cy = spec.cy();
        float lift = RewardChestPaint.ease(t / (float) LIFT), k = clamp((t - LIFT) / (float) (CHARGE - LIFT));
        float sc = 1 + .6F * lift, h = c.h() * sc;
        float ccx = lerp(c.x() + c.w() / 2, cx, lift), ccy = lerp(c.y() + c.h() / 2, cy, lift);
        float shake = pose.still() ? 0 : (float) Math.pow(k, 1.4) * (t < SPLIT ? 1 : 0);
        ccx += (float) Math.sin(ph / 14.0) * 2.4F * shake; ccy += (float) Math.cos(ph / 11.0) * 1.2F * shake + pose.bob();
        float pump = 1 + .22F * k + (t > CHARGE ? .5F * Math.min(1, (t - CHARGE) / 180F) : 0);
        return new float[] {ccx, ccy - h / 2 + (h - 11 * sc) / 2F - 2, 2 * sc * pump * .82F};
    }
    /** Soft radial light in an ellipse: stacked faint ellipses that fade to nothing at the rim. {@code a}: the centre's opacity. */
    static void ellipse(SaoSurface s, float x, float y, float rx, float ry, int color, float a) { ellipse(s, x, y, rx, ry, color, a, 1); }
    /** A soft ellipse of stacked layers; {@code keep} 0..1 draws only that share of them, the innermost (it shrinks to the centre). */
    static void ellipse(SaoSurface s, float x, float y, float rx, float ry, int color, float a, float keep) {
        if (a <= .004F || rx <= 0 || ry <= 0 || keep <= 0) { return; } int n = 40, m = 44; float first = n * (1 - Math.min(1, keep));
        for (int i = (int) first; i < n; i++) {
            float k = 1 - Math.max(i, first) / n; float[] pts = new float[m * 2];
            for (int j = 0; j < m; j++) { double ang = j * 2 * Math.PI / m; pts[2 * j] = x + (float) Math.cos(ang) * rx * k; pts[2 * j + 1] = y + (float) Math.sin(ang) * ry * k; }
            s.poly(SaoPalette.alpha(color, a / n), pts);
        }
    }
    static void arc(SaoSurface s, int c, float x, float y, double a0, double a1, float r0, float r1) {
        s.poly(c, x + (float) Math.cos(a0) * r0, y + (float) Math.sin(a0) * r0, x + (float) Math.cos(a1) * r0, y + (float) Math.sin(a1) * r0,
                x + (float) Math.cos(a1) * r1, y + (float) Math.sin(a1) * r1, x + (float) Math.cos(a0) * r1, y + (float) Math.sin(a0) * r1);
    }
    static float clamp(float v) { return Math.max(0, Math.min(1, v)); }
    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
