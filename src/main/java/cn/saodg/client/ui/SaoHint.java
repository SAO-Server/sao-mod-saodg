package cn.saodg.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** SAODG's hint card in place of the vanilla purple tooltip: same lines, same pointer anchor, the SAO card. */
public final class SaoHint {
    private SaoHint() {}
    public static final int PAD = SaoPainter.HINT_PAD, LINE = SaoPainter.HINT_LINE;

    public static void render(GuiGraphics graphics, List<FormattedCharSequence> lines, int mouseX, int mouseY) {
        if (lines == null || lines.isEmpty()) { return; }
        var font = Minecraft.getInstance().font; var palette = SaodgTheme.palette();
        int widest = 0; for (var line : lines) { widest = Math.max(widest, font.width(line)); }
        int[] size = SaoPainter.hintSize(widest, lines.size());
        int[] at = SaoPainter.hintPlace(mouseX, mouseY, size[0], size[1], graphics.guiWidth(), graphics.guiHeight());
        graphics.pose().pushPose(); graphics.pose().translate(0, 0, 400);
        var surface = new GuiSurface(graphics);
        SaoPainter.hintCard(surface, palette, at[0], at[1], size[0], size[1], size[2]);
        surface.flush();
        int y = at[1] + PAD;
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(font, lines.get(i), at[0] + PAD, y, i == 0 ? palette.title() : palette.ink(), false);
            y += LINE + (i == 0 && lines.size() > 1 ? 3 : 0);
        }
        graphics.pose().popPose();
    }
}
