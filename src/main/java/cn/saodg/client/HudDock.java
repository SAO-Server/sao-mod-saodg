package cn.saodg.client;

/**
 * Default home of the dungeon HUD and its notice cards when the SAO interface pack's HUD is on screen: the left-edge
 * pocket under the pack's HP plate and party rows, left of its SP arc and above its armour panel. Nothing of the pack
 * is read; the pocket comes from the pack's default layout measured at 720p and 1080p (party of five, boss bar on),
 * interpolated on the GUI height. Top centre (boss bar, Jade), the right side (minimap, LV badge, quest card, skill
 * column) and the crosshair stay clear at every size.
 */
public record HudDock(int x0, int y0, int x1, int y1) {
    static final int[] HEIGHTS = {240, 270, 360, 540};
    /** Bottom of the pack's HP plate plus four party rows. */
    static final int[] PARTY_BOTTOM = {132, 147, 148, 148};
    /** Screen centre to the leftmost ink of the SP arc (its value number included). */
    static final int[] ARC_REACH = {86, 158, 228, 228};
    /** Top of the pack's armour panel at the bottom left. */
    static final int[] ARMOUR_TOP = {176, 197, 288, 469};
    public static final int MARGIN = 5, LEFT = 4;
    /** Default anchors: the dock is in use while the HUD sliders sit here (Reset returns to it). */
    public static final double DEFAULT_X = 0.0, DEFAULT_Y = 0.5;

    public int width() { return x1 - x0; }
    public int height() { return y1 - y0; }

    static double at(int[] values, int height) {
        if (height <= HEIGHTS[0]) { return values[0] * height / (double) HEIGHTS[0]; }
        for (int i = 1; i < HEIGHTS.length; i++) {
            if (height <= HEIGHTS[i]) { double t = (height - HEIGHTS[i - 1]) / (double) (HEIGHTS[i] - HEIGHTS[i - 1]); return values[i - 1] + (values[i] - values[i - 1]) * t; }
        }
        int n = HEIGHTS.length - 1; double slope = (values[n] - values[n - 1]) / (double) (HEIGHTS[n] - HEIGHTS[n - 1]);
        return values[n] + slope * (height - HEIGHTS[n]);
    }

    public static HudDock zone(int width, int height) {
        int top = (int) Math.ceil(at(PARTY_BOTTOM, height)) + MARGIN;
        int bottom = (int) Math.floor(at(ARMOUR_TOP, height)) - MARGIN;
        int right = (int) Math.floor(width / 2.0 - at(ARC_REACH, height)) - MARGIN;
        return new HudDock(LEFT, top, Math.max(LEFT + 1, right), Math.max(top + 1, bottom));
    }

    /** Smallest HUD scale whose 8-unit lettering is still about 9.5 screen pixels tall. */
    public static double readable(double guiScale) { return 9.5 / (8 * Math.max(1, guiScale)); }

    public record Placement(int x, int y, double scale, boolean horizontal) {}

    public static boolean docked(double anchorX, double anchorY) { return anchorX == DEFAULT_X && anchorY == DEFAULT_Y; }

    /**
     * Docked: the larger of the stacked and side-by-side arrangements that fits the pocket, never above the player's
     * scale and never below {@link #readable}. Moved by the player: the old free placement, stacked.
     */
    public static Placement place(int width, int height, double guiScale, int[] stacked, int[] side, double preferred, double anchorX, double anchorY) {
        double cap = Double.isFinite(preferred) && preferred > 0 ? preferred : .85;
        if (!docked(anchorX, anchorY)) {
            var free = HudLayout.fit(width, height, stacked[0], stacked[1], cap, anchorX, anchorY);
            return new Placement(free.x(), free.y(), free.scale(), false);
        }
        var zone = zone(width, height);
        double a = fit(zone, stacked, cap), b = fit(zone, side, cap);
        boolean horizontal = b > a + 1e-6;
        return new Placement(zone.x0(), zone.y0(), Math.max(horizontal ? b : a, Math.min(cap, readable(guiScale))), horizontal);
    }
    /** Where a SYSTEM card goes, how large it is drawn and how wide it is (in card units). */
    public record Card(double x, double y, double scale, int width) {}
    /** The HUD and the card placed together as one column. */
    public record Stack(Placement hud, Card card) {}
    /** HUD units between the HUD's blocks, and between the HUD and the card under it. */
    static final int GAP = 4;
    /** Units the card eases down from while it fades in (DungeonHudPainter.NOTICE_DROP). */
    static final double DROP = 3;

    /** No HUD on screen: the card takes the HUD's own spot, docked or moved, at the HUD card's width. */
    public static Card card(int width, int height, double guiScale, int cardW, int cardH, double preferred, double anchorX, double anchorY) {
        int[] size = {cardW, cardH};
        var place = place(width, height, guiScale, size, size, preferred, anchorX, anchorY);
        return new Card(place.x(), place.y(), place.scale(), cardW);
    }

    /**
     * The HUD and the card as one column: the card is the HUD's width, on its left edge, at its scale, under it with
     * the HUD's gap. Docked, the column stays in the pocket and both shrink together when it is too tall (never under
     * {@link #readable}); if the pocket is too small even then, the card goes under the HUD on the screen. A moved
     * HUD: under it, else above it, else both shrink. The HUD is never hidden.
     */
    public static Stack stack(int width, int height, double guiScale, Placement hud, int[] hudSize, int cardH,
                              double preferred, boolean docked) {
        double cap = Double.isFinite(preferred) && preferred > 0 ? preferred : .85, floor = Math.min(cap, readable(guiScale));
        double s = hud.scale(), hh = hudSize[1] * s; int cw = hudSize[0];
        int y0, y1;
        if (docked) { var zone = zone(width, height); y0 = zone.y0(); y1 = zone.y1(); }
        else { y0 = MARGIN - 1; y1 = height - MARGIN + 1; }
        int bottom = height - MARGIN + 1;
        double below = hud.y() + hh + GAP * s, above = hud.y() - (GAP + cardH) * s;
        if (below + cardH * s <= y1) { return new Stack(hud, new Card(hud.x(), below, s, cw)); }
        if (!docked && above - DROP * s >= y0) { return new Stack(hud, new Card(hud.x(), above, s, cw)); }
        double shrunk = Math.min(s, (y1 - hud.y()) / (double) (hudSize[1] + GAP + cardH));
        if (shrunk >= floor - 1e-9) {
            var small = new Placement(hud.x(), hud.y(), shrunk, hud.horizontal());
            return new Stack(small, new Card(hud.x(), hud.y() + (hudSize[1] + GAP) * shrunk, shrunk, cw));
        }
        // The pocket is too small even at the readable size: under the HUD on the screen, else above it.
        if (below + cardH * s <= bottom) { return new Stack(hud, new Card(hud.x(), below, s, cw)); }
        if (above - DROP * s >= MARGIN - 1) { return new Stack(hud, new Card(hud.x(), above, s, cw)); }
        double fit = Math.max(floor, (bottom - hud.y()) / (double) (hudSize[1] + GAP + cardH));
        var small = new Placement(hud.x(), hud.y(), fit, hud.horizontal());
        return new Stack(small, new Card(hud.x(), hud.y() + (hudSize[1] + GAP) * fit, fit, cw));
    }

    /** Prefer the shared column, but retain the PR's separate placement when the readable column leaves the dock. */
    public static Stack column(int width, int height, double guiScale, Placement hud, int[] hudSize, int cardH,
                               int fallbackWidth, int fallbackHeight, double preferred, boolean docked) {
        var joined = stack(width, height, guiScale, hud, hudSize, cardH, preferred, docked);
        var c = joined.card(); var h = joined.hud(); var zone = zone(width, height);
        double right = c.x() + c.width() * c.scale(), bottom = c.y() + cardH * c.scale();
        boolean onScreen = c.x() >= 4 && c.y() - DROP * c.scale() >= 4 && right <= width - 4 && bottom <= height - 4
                && h.x() >= 4 && h.y() >= 4 && h.x() + hudSize[0] * h.scale() <= width - 4 && h.y() + hudSize[1] * h.scale() <= height - 4;
        boolean inDock = !docked || c.x() >= zone.x0() && c.y() - DROP * c.scale() >= zone.y0()
                && right <= zone.x1() && bottom <= zone.y1();
        if (onScreen && inDock) { return joined; }
        var separate = notice(width, height, guiScale, preferred, fallbackWidth, fallbackHeight, hud, hudSize);
        return new Stack(hud, new Card(separate.x(), separate.y(), separate.scale(), fallbackWidth));
    }

    private static double fit(HudDock zone, int[] size, double cap) {
        return Math.min(cap, Math.min(zone.width() / (double) size[0], zone.height() / (double) size[1]));
    }

    /** A separate notification card: prefer the dock, then a visible position beside the actual HUD. */
    public static Placement notice(int width, int height, double guiScale, double preferred, int cardWidth, int cardHeight,
                                   Placement hud, int[] hudSize) {
        var zone = zone(width, height);
        double scale = Math.max(fit(zone, new int[] {cardWidth, cardHeight}, preferred), Math.min(preferred, readable(guiScale)));
        scale = Math.min(scale, Math.min((width - 8.0) / cardWidth, (height - 8.0) / cardHeight));
        int w = (int) Math.ceil(cardWidth * scale), h = (int) Math.ceil(cardHeight * scale);
        if (hud == null) { return new Placement(zone.x0(), Math.min(zone.y0(), height - h - 4), scale, false); }
        int hw = (int) Math.ceil(hudSize[0] * hud.scale()), hh = (int) Math.ceil(hudSize[1] * hud.scale());
        int gap = 4 + (int) Math.ceil(8 * scale); // include the card's slide-in motion
        int[][] candidates = {{zone.x0(), zone.y0()}, {hud.x(), hud.y() + hh + gap}, {hud.x() + hw + gap, hud.y()},
                {hud.x(), hud.y() - h - gap}, {hud.x() - w - gap, hud.y()},
                {4, 4}, {width - w - 4, 4}, {4, height - h - 4}, {width - w - 4, height - h - 4}};
        Placement fallback = null;
        for (int[] at : candidates) {
            int x = at[0], y = at[1];
            if (x < 4 || y < 4 || x + w > width - 4 || y + h > height - 4) { continue; }
            if (x - gap < hud.x() + hw && x + w + gap > hud.x() && y - gap < hud.y() + hh && y + h + gap > hud.y()) { continue; }
            var place = new Placement(x, y, scale, false);
            if (x >= zone.x0() && y >= zone.y0() && x + w <= zone.x1() && y + h <= zone.y1()) { return place; }
            if (fallback == null) { fallback = place; }
        }
        // At 720p the main pocket cannot hold both cards legibly. The lower left gap sits between
        // the armour panel (x <= 48), the hotbar (centre +/- 100), and below the SP arc (height - 60).
        int lowerWidth = width / 2 - 104 - 52 - 1, lowerHeight = 52;
        double lowerScale = Math.min(preferred, Math.min(lowerWidth / (double) (cardWidth + 8), lowerHeight / (double) cardHeight));
        if (lowerScale >= Math.min(preferred, readable(guiScale))) {
            var lower = new Placement(52 + (int) Math.ceil(8 * lowerScale), height - 56, lowerScale, false);
            if (!overlaps(lower, new int[] {cardWidth, cardHeight}, hud, hudSize)) { return lower; }
        }
        // Only a viewport almost entirely occupied by a freely enlarged HUD can exhaust these positions.
        // Keep the notice on screen; the caller can temporarily omit that HUD instead of drawing over it.
        return fallback != null ? fallback : new Placement(4, 4, scale, false);
    }

    public static boolean overlaps(Placement a, int[] aSize, Placement b, int[] bSize) {
        return a.x() < b.x() + bSize[0] * b.scale() && a.x() + aSize[0] * a.scale() > b.x()
                && a.y() < b.y() + bSize[1] * b.scale() && a.y() + aSize[1] * a.scale() > b.y();
    }
}
