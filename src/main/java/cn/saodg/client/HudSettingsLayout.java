package cn.saodg.client;

/** Panel and bands of the local display settings window; rows and the two footer buttons keep their old places. */
public record HudSettingsLayout(int screenWidth, int screenHeight) {
    public static final int ROWS = 6;
    public int panelWidth() { return Math.min(300, screenWidth - 16); }
    public int panelHeight() { return Math.min(268, screenHeight - 12); }
    public int left() { return (screenWidth - panelWidth()) / 2; }
    public int top() { return (screenHeight - panelHeight()) / 2; }
    /** Every row that fits above the footer; the local note never takes a row's place (it hides instead). */
    public int visibleRows() { return Math.max(0, Math.min(ROWS, (panelHeight() - 60) / 23)); }
    /** SAO painter: reserve title/footer, local hint and a scroll range line before 26-pixel rows. */
    public int saoVisibleRows() { return Math.max(1, Math.min(ROWS, (panelHeight() - 112) / 26)); }
    public int rowY(int visibleIndex) { return top() + 35 + visibleIndex * 23; }
    /** The local-only note, just above the footer (upstream 0.41.66 moved it off the rows). */
    public int hintY() { return top() + panelHeight() - 56; }
    /** The note shows when all rows are on and its line clears the last row (1080p GUI 3: yes; 720p GUI 3: no). */
    public boolean showHint() { return visibleRows() == ROWS && hintY() >= rowY(ROWS - 1) + 24; }
    public int buttonY() { return top() + panelHeight() - 28; }
    public int buttonWidth() { return (panelWidth() - 28) / 2; }
    public int header() { return 30; }
    public int footer() { return 28; }
}
