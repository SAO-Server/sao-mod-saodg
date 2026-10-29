package cn.saodg.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

/** Local client preferences; no server request or change to gameplay rules. */
public final class HudSettingsScreen extends Screen {
    private final Screen parent;
    private int left, top, panelWidth, panelHeight;
    private int rowScroll, visibleRows;

    public HudSettingsScreen(Screen parent) {
        super(Component.translatable("saodg.display.title")); this.parent = parent;
    }

    @Override protected void init() {
        panelWidth = Math.min(300, width - 16); panelHeight = Math.min(222, height - 12);
        left = (width - panelWidth) / 2; top = (height - panelHeight) / 2;
        visibleRows = panelHeight >= 200 ? 5 : Math.max(1, Math.min(4, (panelHeight - 76) / 23));
        rowScroll = Math.max(0, Math.min(rowScroll, 5 - visibleRows));
        row(Button.builder(toggle("saodg.display.hud", ClientOptions.HUD.get()), button -> {
            ClientOptions.HUD.set(!ClientOptions.HUD.get()); button.setMessage(toggle("saodg.display.hud", ClientOptions.HUD.get()));
        }).bounds(left + 12, 0, panelWidth - 24, 20).build(), 0);
        row(Button.builder(toggle("saodg.display.minimap", ClientOptions.MINIMAP.get()), button -> {
            ClientOptions.MINIMAP.set(!ClientOptions.MINIMAP.get()); button.setMessage(toggle("saodg.display.minimap", ClientOptions.MINIMAP.get()));
        }).bounds(left + 12, 0, panelWidth - 24, 20).build(), 1);
        row(new PreferenceSlider("saodg.display.scale", ClientOptions.SCALE, .5, 2), 2);
        row(new PreferenceSlider("saodg.display.horizontal", ClientOptions.X, 0, 1), 3);
        row(new PreferenceSlider("saodg.display.vertical", ClientOptions.Y, 0, 1), 4);
        int buttonWidth = (panelWidth - 28) / 2;
        addRenderableWidget(Button.builder(Component.translatable("saodg.display.reset"), button -> {
            ClientOptions.HUD.set(ClientOptions.HUD.getDefault()); ClientOptions.MINIMAP.set(ClientOptions.MINIMAP.getDefault());
            ClientOptions.SCALE.set(ClientOptions.SCALE.getDefault()); ClientOptions.X.set(ClientOptions.X.getDefault()); ClientOptions.Y.set(ClientOptions.Y.getDefault());
            rowScroll = 0; rebuildWidgets();
        }).bounds(left + 12, top + panelHeight - 28, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(left + 16 + buttonWidth, top + panelHeight - 28, buttonWidth, 20).build());
    }

    private void row(AbstractWidget widget, int index) {
        widget.setY(top + 35 + (index - rowScroll) * 23);
        widget.visible = index >= rowScroll && index < rowScroll + visibleRows;
        widget.active = widget.visible; addRenderableWidget(widget);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (visibleRows < 5 && mouseX >= left && mouseX < left + panelWidth && mouseY >= top && mouseY < top + panelHeight && delta != 0) {
            rowScroll = Math.max(0, Math.min(5 - visibleRows, rowScroll + (delta > 0 ? -1 : 1))); rebuildWidgets(); return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private static Component toggle(String key, boolean enabled) {
        return Component.translatable(key, Component.translatable(enabled ? "options.on" : "options.off"));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { ClientOptions.SPEC.save(); }
    @Override public void onClose() { if (minecraft != null) { minecraft.setScreen(parent); } }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF0101A25);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xBD508DAB);
        graphics.drawCenteredString(font, title, left + panelWidth / 2, top + 13, 0xEAF8FF);
        if (visibleRows == 5) { graphics.drawWordWrap(font, Component.translatable("saodg.display.local_hint"), left + 12, top + 154, panelWidth - 24, 0xA6BDCB); }
        else { graphics.drawString(font, Component.translatable("saodg.display.scroll", rowScroll + 1, rowScroll + visibleRows), left + 12, top + 35 + visibleRows * 23 + 4, 0xA6BDCB); }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private final class PreferenceSlider extends AbstractSliderButton {
        private final String key;
        private final ForgeConfigSpec.DoubleValue preference;
        private final double minimum, maximum;
        PreferenceSlider(String key, ForgeConfigSpec.DoubleValue preference, double minimum, double maximum) {
            super(left + 12, 0, panelWidth - 24, 20, Component.empty(), (preference.get() - minimum) / (maximum - minimum));
            this.key = key; this.preference = preference; this.minimum = minimum; this.maximum = maximum; updateMessage();
        }
        @Override protected void updateMessage() { setMessage(Component.translatable(key, (int) Math.round(preference.get() * 100))); }
        @Override protected void applyValue() {
            preference.set(Math.round((minimum + value * (maximum - minimum)) * 100) / 100.0); updateMessage();
        }
    }
}
