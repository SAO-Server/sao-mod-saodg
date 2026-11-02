package cn.saodg.client;

/** Bands of the SAO window behind the dungeon menu: the header holds title, display button and tabs; the footer Done. */
public record DungeonWindowLayout(int width, int height) {
    public int header() { return 47; }
    public int footer() { return 30; }
    public int footerTop() { return height - footer(); }
    public int titleY() { return 9; }
    public int tabY() { return 26; }
    public int tabHeight() { return 20; }
}
