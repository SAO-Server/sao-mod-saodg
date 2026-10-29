package cn.saodg.client;

/** Keeps the exploration grid and member cards above the map legend. */
public record MapPanelLayout(int width, int height) {
    public int mapTop() { return 65; }
    public int legendTop() { return height - 72; }
    public int cellSize() { return Math.max(1, Math.min(32, Math.min((width - 160) / 6, (legendTop() - mapTop() - 8) / 6))); }
    public int memberX() { return cellSize() * 6 + 30; }
    public int memberWidth() { return Math.max(1, width - memberX() - 12); }
    public int memberTop() { return 119; }
    public int memberBottom() { return legendTop() - 7; }
    public int memberRows() { return Math.max(1, Math.min(4, (memberBottom() - memberTop()) / 25)); }
    public int clampScroll(int scroll, int members) { return Math.max(0, Math.min(scroll, Math.max(0, members - memberRows()))); }
}
