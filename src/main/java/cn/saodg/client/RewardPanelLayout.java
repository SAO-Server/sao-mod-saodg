package cn.saodg.client;

/** Shared bounds for reward widgets and the independently scrolling detail area. */
public record RewardPanelLayout(int width, int height) {
    public int listWidth() { return Math.min(112, Math.max(72, (width - 32) / 3)); }
    public int detailX() { return listWidth() + 22; }
    public int detailWidth() { return Math.max(1, width - detailX() - 12); }
    public int pagingY() { return height - 102; }
    public int utilityY() { return height - 78; }
    public int actionY() { return height - 54; }
    public int pageSize() { return Math.max(1, Math.min(4, (pagingY() - 68) / 25)); }
    public int detailTop() { return 124; }
    public int detailBottom() { return Math.max(detailTop() + 1, utilityY() - 7); }

    // ---- chest tier strip (SAO cards between the two tier arrows) ----
    /** Offer state line above the tier cards. */
    public int stateY() { return 58; }
    public int tierTop() { return 70; }
    public int tierHeight() { return 48; }
    public int arrowWidth() { return 14; }
    public int arrowY() { return tierTop() + (tierHeight() - 20) / 2; }
    public int rightArrowX() { return detailX() + detailWidth() - arrowWidth(); }
    public int cardsLeft() { return detailX() + arrowWidth() + 4; }
    public int cardsRight() { return rightArrowX() - 4; }
    public static final int CARD_GAP = 4, CARD_MIN = 40, CARD_MAX = 96;
    /** How many tier cards fit side by side (at least one). */
    public int visibleCards(int count) {
        return Math.max(1, Math.min(Math.max(1, count), (cardsRight() - cardsLeft() + CARD_GAP) / (CARD_MIN + CARD_GAP)));
    }
    /** First choice shown, keeping the current choice in view. */
    public int firstCard(int count, int current) {
        int visible = visibleCards(count);
        return Math.max(0, Math.min(Math.max(0, count - visible), current - visible / 2));
    }
    public int cardWidth(int count) {
        int visible = visibleCards(count);
        return Math.max(1, Math.min(CARD_MAX, (cardsRight() - cardsLeft() - CARD_GAP * (visible - 1)) / visible));
    }
    /** Left edge of the {@code slot}-th visible card; the row is centred between the arrows. */
    public int cardX(int count, int slot) {
        int visible = visibleCards(count), w = cardWidth(count), row = visible * w + (visible - 1) * CARD_GAP;
        return cardsLeft() + (cardsRight() - cardsLeft() - row) / 2 + slot * (w + CARD_GAP);
    }
    /** Reward rows: a slot well and its label; same 20-unit pitch as before. */
    public static final int ROW_PITCH = 20, COST_HEIGHT = 24;
    public int wellX() { return detailX() + 1; }
    public int itemLabelX() { return detailX() + 22; }
}
