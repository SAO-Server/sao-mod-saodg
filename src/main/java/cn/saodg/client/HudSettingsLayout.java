package cn.saodg.client;

/** Panel and bands of the local display settings window; rows and the two footer buttons keep their old places. */
public record HudSettingsLayout(int screenWidth, int screenHeight) {
    public static final int ROWS = 6;
    public int panelWidth() { return Math.min(300, screenWidth - 16); }
    public int panelHeight() { return Math.min(244, screenHeight - 12); }
    public int left() { return (screenWidth - panelWidth()) / 2; }
    public int top() { return (screenHeight - panelHeight()) / 2; }
    public int visibleRows() { return Math.max(0, Math.min(ROWS, (panelHeight() - 60) / 23)); }
    public int rowY(int visibleIndex) { return top() + 35 + visibleIndex * 23; }
    public int buttonY() { return top() + panelHeight() - 28; }
    public int buttonWidth() { return (panelWidth() - 28) / 2; }
    public int header() { return 30; }
    public int footer() { return 28; }
}
