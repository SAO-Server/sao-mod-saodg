package cn.saodg.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * A vanilla Button painted as an SAO row. Only {@link #renderWidget} changes: bounds, press handling, activation,
 * focus, narration and tooltips are Button's own, so the hit box is exactly the painted row.
 */
public class SaoButton extends Button {
    private final SaoPainter.Role role;

    public SaoButton(int x, int y, int width, int height, Component message, OnPress onPress, SaoPainter.Role role) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.role = role;
    }

    public SaoPainter.Role role() { return role; }

    @Override protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        boolean keyboard = isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
        var surface = new GuiSurface(graphics);
        // A TAB or SELECT that is inactive is the chosen one (the screens disable the current tab / offer).
        boolean chosen = !active && (role == SaoPainter.Role.TAB || role == SaoPainter.Role.SELECT);
        SaoPainter.button(surface, SaodgTheme.palette(), getX(), getY(), width, height, getMessage().getString(), role,
                active, isHovered, keyboard, chosen);
        surface.flush();
    }
}
