package cn.saodg.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Width-bounded text that retains the complete label, including dynamic counts. */
final class UiText {
    static void line(GuiGraphics graphics, Font font, Component text, int x, int y, int width, int color) {
        line(graphics, font, text, x, y, width, color, true);
    }

    /** As {@link #line}, with or without the drop shadow (the SAO sheets never shadow their ink). */
    static void line(GuiGraphics graphics, Font font, Component text, int x, int y, int width, int color, boolean shadow) {
        float scale = Math.min(1F, Math.max(1, width) / (float) Math.max(1, font.width(text)));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y + (1 - scale) * font.lineHeight / 2, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(font, text, 0, 0, color, shadow);
        graphics.pose().popPose();
    }

    static void centered(GuiGraphics graphics, Font font, Component text, int center, int y, int width, int color) {
        centered(graphics, font, text, center, y, width, color, true);
    }

    static void centered(GuiGraphics graphics, Font font, Component text, int center, int y, int width, int color, boolean shadow) {
        int drawnWidth = Math.min(Math.max(1, width), font.width(text));
        line(graphics, font, text, center - drawnWidth / 2, y, width, color, shadow);
    }

    private UiText() {}
}
