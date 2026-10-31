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
    /** Where a SYSTEM card goes and how large it is drawn. */
    public record Card(double x, double y, double scale) {}
    /** The HUD and the card placed together so they never overlap. */
    public record Stack(Placement hud, Card card) {}
    /** Card units the card slides in from the left; a card beside the HUD keeps this much extra room. */
    static final int SLIDE = 8;
    /** HUD units between the HUD's blocks, and between the HUD and a stacked card. */
    static final int GAP = 4;

    /** Today's card on its own: the dock's top left, as large as the pocket allows, never below {@link #readable}. */
    public static Card card(int width, int height, double guiScale, int cardW, int cardH, double preferred) {
        double cap = Double.isFinite(preferred) && preferred > 0 ? preferred : .85;
        var zone = zone(width, height);
        double scale = Math.min(cap, Math.min(zone.width() / (double) cardW, zone.height() / (double) cardH));
        return new Card(zone.x0(), zone.y0(), Math.max(scale, Math.min(cap, readable(guiScale))));
    }

    /**
     * The card and the drawn HUD together. Docked: stacked in the pocket, card under the HUD with the HUD's gap at the
     * HUD's scale; both shrink together (never under {@link #readable}) when the stack is too tall; beside the HUD when
     * even that does not fit; then below or beside it on the screen. Moved: today's card, unless it would cover the HUD,
     * in which case it goes under the HUD, else above, else both shrink, else beside it. The HUD is never hidden.
     */
    public static Stack stack(int width, int height, double guiScale, Placement hud, int[] hudSize, int cardW, int cardH,
                              double preferred, boolean docked) {
        double cap = Double.isFinite(preferred) && preferred > 0 ? preferred : .85, floor = Math.min(cap, readable(guiScale));
        double s = hud.scale(), hw = hudSize[0] * s, hh = hudSize[1] * s;
        var alone = card(width, height, guiScale, cardW, cardH, preferred);
        if (!docked && !overlaps(hud.x(), hud.y(), hw, hh, alone, cardW, cardH)) { return new Stack(hud, alone); }
        int x0, y0, x1, y1;
        if (docked) { var zone = zone(width, height); x0 = zone.x0(); y0 = zone.y0(); x1 = zone.x1(); y1 = zone.y1(); }
        else { x0 = MARGIN - 1; y0 = MARGIN - 1; x1 = width - MARGIN + 1; y1 = height - MARGIN + 1; }
        // Under the HUD, at the HUD's scale.
        double below = hud.y() + hh + GAP * s;
        if (below + cardH * s <= y1) { return new Stack(hud, new Card(cardX(hud.x(), cardW * s, x0, width), below, s)); }
        // Above it.
        double above = hud.y() - GAP * s - cardH * s;
        if (!docked && above >= y0) { return new Stack(hud, new Card(cardX(hud.x(), cardW * s, x0, width), above, s)); }
        // Both shrink together, the HUD keeping its top left.
        double shrunk = Math.min(s, (y1 - hud.y()) / (double) (hudSize[1] + GAP + cardH));
        if (shrunk >= floor - 1e-9) {
            var small = new Placement(hud.x(), hud.y(), shrunk, hud.horizontal());
            return new Stack(small, new Card(cardX(hud.x(), cardW * shrunk, x0, width), hud.y() + (hudSize[1] + GAP) * shrunk, shrunk));
        }
        // Beside it, room left for the slide-in.
        double right = hud.x() + hw + (GAP + SLIDE) * s;
        if (right + cardW * s <= x1) { return new Stack(hud, new Card(right, hud.y(), s)); }
        double left = hud.x() - (GAP + cardW) * s;
        if (!docked && left - SLIDE * s >= x0) { return new Stack(hud, new Card(left, hud.y(), s)); }
        // The pocket is too small even at the readable size: the nearest free spot on the screen.
        int bottom = height - MARGIN + 1;
        if (below + cardH * s <= bottom) { return new Stack(hud, new Card(cardX(hud.x(), cardW * s, x0, width), below, s)); }
        if (above >= MARGIN - 1) { return new Stack(hud, new Card(cardX(hud.x(), cardW * s, x0, width), above, s)); }
        return new Stack(hud, new Card(Math.min(right, width - cardW * s - 1), hud.y(), s));
    }
    private static double cardX(int hudX, double cardWidth, int left, int width) {
        return Math.max(left, Math.min(hudX, width - MARGIN + 1 - cardWidth));
    }
    private static boolean overlaps(double x, double y, double w, double h, Card card, int cardW, int cardH) {
        double cx0 = card.x() - SLIDE * card.scale(), cx1 = card.x() + cardW * card.scale(), cy1 = card.y() + cardH * card.scale();
        return cx0 < x + w && x < cx1 && card.y() < y + h && y < cy1;
    }

    private static double fit(HudDock zone, int[] size, double cap) {
        return Math.min(cap, Math.min(zone.width() / (double) size[0], zone.height() / (double) size[1]));
    }
}
