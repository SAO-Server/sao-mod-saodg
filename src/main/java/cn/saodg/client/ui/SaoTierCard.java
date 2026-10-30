package cn.saodg.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** One reward-chest tier as an SAO card; its widget bounds are the card that is drawn. Inactive once a tier is locked. */
public class SaoTierCard extends Button {
    private final String tier;
    private final boolean chosen;

    public SaoTierCard(int x, int y, int width, int height, Component message, String tier, boolean chosen, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.tier = tier; this.chosen = chosen;
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        var surface = new GuiSurface(graphics);
        SaoPainter.tierCard(surface, SaodgTheme.palette(), getX(), getY(), width, height, getMessage().getString(), tier,
                chosen, isHovered || isFocused(), active);
        surface.flush();
    }
}
