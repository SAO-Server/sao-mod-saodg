package cn.saodg.client.ui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import cn.saodg.client.ui.type.SaoType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

/** The SAO painter on the game's GuiGraphics: polygons go to the GUI buffer in draw order, text in {@link SaoType}. */
public final class GuiSurface implements SaoSurface {
    private final GuiGraphics graphics;
    private final Font font;

    public GuiSurface(GuiGraphics graphics) { this(graphics, SaoType.body()); }
    public GuiSurface(GuiGraphics graphics, Font font) { this.graphics = graphics; this.font = font; }

    @Override public void fill(float x0, float y0, float x1, float y1, int argb) {
        if (x1 <= x0 || y1 <= y0 || (argb >>> 24) == 0) { return; }
        if (x0 == Math.round(x0) && y0 == Math.round(y0) && x1 == Math.round(x1) && y1 == Math.round(y1)) {
            graphics.fill((int) x0, (int) y0, (int) x1, (int) y1, argb); return;
        }
        poly(argb, x0, y0, x0, y1, x1, y1, x1, y0);
    }

    @Override public void poly(int argb, float... xy) {
        int points = xy.length / 2; if (points < 3 || (argb >>> 24) == 0) { return; }
        var matrix = graphics.pose().last().pose();
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.gui());
        int a = argb >>> 24, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        // A fan of quads wound as GuiGraphics.fill winds (top-left, bottom-left, bottom-right: negative cross product), since the GUI type culls.
        for (int i = 1; i + 1 < points; i++) {
            float[] order = {xy[0], xy[1], xy[2 * i], xy[2 * i + 1], xy[2 * i + 2], xy[2 * i + 3], xy[2 * i + 2], xy[2 * i + 3]};
            if (cross(xy[0], xy[1], xy[2 * i], xy[2 * i + 1], xy[2 * i + 2], xy[2 * i + 3]) > 0) {
                order = new float[] {xy[0], xy[1], xy[2 * i + 2], xy[2 * i + 3], xy[2 * i], xy[2 * i + 1], xy[2 * i], xy[2 * i + 1]};
            }
            for (int k = 0; k < 4; k++) { buffer.vertex(matrix, order[2 * k], order[2 * k + 1], 0).color(r, g, b, a).endVertex(); }
        }
    }
    private static float cross(float ax, float ay, float bx, float by, float cx, float cy) { return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax); }

    @Override public void text(String text, float x, float y, int argb) { if (!text.isEmpty()) { graphics.drawString(font, text, x, y, argb, false); } }
    @Override public int textWidth(String text) { return font.width(text); }
    @Override public void heading(String text, float x, float y, int argb) { if (!text.isEmpty()) { graphics.drawString(SaoType.title(), text, x, y, argb, false); } }
    @Override public int headingWidth(String text) { return SaoType.title().width(text); }
    @Override public void text(String text, float x, float y, int argb, float scale) {
        if (Math.abs(scale - 1) < 1e-4) { text(text, x, y, argb); return; }
        graphics.pose().pushPose(); graphics.pose().translate(x, y, 0); graphics.pose().scale(scale, scale, 1);
        text(text, 0, 0, argb); graphics.pose().popPose();
    }

    @Override public void item(String id, int x, int y) {
        var key = ResourceLocation.tryParse(id); if (key == null) { return; }
        var item = ForgeRegistries.ITEMS.getValue(key); if (item == null || item == Items.AIR) { return; }
        graphics.renderItem(new ItemStack(item), x, y);
    }

    /** Draws everything still queued, so lettering drawn later by the caller lands on top. */
    public void flush() { graphics.flush(); }
}
