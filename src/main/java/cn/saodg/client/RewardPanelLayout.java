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
}
