package cn.saodg.client.ui;

import java.util.function.DoubleConsumer;

/**
 * An item's stack count in the chest UI, drawn the way Minecraft places it (the icon's lower right corner, on top of
 * the icon) but in the chips' SAO numerals: the same face as the 珂尔 / EXP balance and the cost chips, white with a thin
 * dark outline so it reads on both themes and on any icon. Sized so two digits stay inside the icon's corner.
 */
public final class ItemCount {
    private ItemCount() {}

    /** The item model sits up to z 150 (+ its depth); vanilla's decorations use 200. The count goes above both. */
    public static final float ITEM_Z = 150, VANILLA_DECORATIONS_Z = 200, Z = 260;
    public static final float SCALE = .8F;
    public static final int INK = 0xFFFFFFFF, OUTLINE = 0xFF0B1220;

    /** The item first, then its count above it at {@link #Z}: the order every chest call site goes through. */
    public static void draw(Runnable item, DoubleConsumer count) { item.run(); count.accept(Z); }

    /** Where the label goes for a 16-unit icon at (x, y): right edge one unit in from the icon's, bottom on its bottom. */
    public static float[] box(SaoSurface s, float x, float y, String label) {
        float w = s.textWidth(label) * SCALE, h = 8 * SCALE;
        return new float[] {x + 16.5F - w, y + 16.5F - h, x + 16.5F, y + 16.5F};
    }

    public static void paint(SaoSurface s, float x, float y, String label, float opacity) {
        if (label.isEmpty() || opacity <= 0) { return; }
        float[] b = box(s, x, y, label); float d = .6F;
        int outline = SaoPalette.alpha(OUTLINE, .9F * opacity), ink = SaoPalette.alpha(INK, opacity);
        s.text(label, b[0] - d, b[1], outline, SCALE); s.text(label, b[0] + d, b[1], outline, SCALE);
        s.text(label, b[0], b[1] - d, outline, SCALE); s.text(label, b[0], b[1] + d, outline, SCALE);
        s.text(label, b[0], b[1], ink, SCALE);
    }
}
