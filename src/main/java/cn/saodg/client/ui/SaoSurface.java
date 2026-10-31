package cn.saodg.client.ui;

/** What the SAO painter draws on: the game's GuiGraphics in the client, Java2D in the headless preview sheets. */
public interface SaoSurface {
    /** Axis-aligned rectangle in GUI units (fractions allowed: a half unit is one device pixel at GUI scale 2). */
    void fill(float x0, float y0, float x1, float y1, int argb);
    /** Convex polygon, x/y pairs. */
    void poly(int argb, float... xy);
    /** The game font, no drop shadow (the SAO sheets never shadow their ink). */
    void text(String text, float x, float y, int argb);
    int textWidth(String text);
    /** Text drawn at {@code scale} from its top-left corner; surfaces that cannot scale draw it full size. */
    default void text(String text, float x, float y, int argb, float scale) { text(text, x, y, argb); }
    /** An item sprite at a 16x16 origin; the preview draws a stand-in. */
    default void item(String id, int x, int y) {}
}
