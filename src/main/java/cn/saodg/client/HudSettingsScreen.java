package cn.saodg.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import cn.saodg.client.ui.GuiSurface;
import cn.saodg.client.ui.SaoButton;
import cn.saodg.client.ui.SaoHint;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaoPainter.Role;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.ui.SaodgTheme;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

/** Local client preferences; no server request or change to gameplay rules. */
public final class HudSettingsScreen extends Screen {
    private final cn.saodg.client.view.ScreenUi ui = new cn.saodg.client.view.ScreenUi(this, cn.saodg.client.view.ScreenUi.Surface.DISPLAY, this::uiModel);
    public cn.saodg.client.view.UiControls uiControls() { return ui.controls(); }
    private static final int ROWS = 7;
    private final Screen parent;
    private int left, top, panelWidth, panelHeight;
    private int rowScroll, visibleRows;
    private long opened;
    private SaoPalette palette = SaoPalette.DARK;
    private java.util.List<net.minecraft.util.FormattedCharSequence> hint;

    public HudSettingsScreen(Screen parent) {
        super(Component.translatable("saodg.display.title")); this.parent = parent;
    }

    @Override protected void init() {
        font = cn.saodg.client.ui.type.SaoType.screen(font, ui);
        var layout = new HudSettingsLayout(width, height);
        panelWidth = layout.panelWidth(); panelHeight = layout.panelHeight();
        left = layout.left(); top = layout.top();
        visibleRows = ui.installed() ? layout.saoVisibleRows() : layout.visibleRows();
        rowScroll = Math.max(0, Math.min(rowScroll, ROWS - visibleRows));
        row(sao(toggle("saodg.display.hud", ClientOptions.HUD.get()), button -> {
            ClientOptions.HUD.set(!ClientOptions.HUD.get()); button.setMessage(toggle("saodg.display.hud", ClientOptions.HUD.get()));
        }), 0);
        row(sao(toggle("saodg.display.minimap", ClientOptions.MINIMAP.get()), button -> {
            ClientOptions.MINIMAP.set(!ClientOptions.MINIMAP.get()); button.setMessage(toggle("saodg.display.minimap", ClientOptions.MINIMAP.get()));
        }), 1);
        row(new PreferenceSlider("saodg.display.map_size", ClientOptions.MAP_SIZE, .75, 1.25), 2);
        row(sao(toggle("saodg.display.team", ClientOptions.TEAM.get()), button -> {
            ClientOptions.TEAM.set(!ClientOptions.TEAM.get()); button.setMessage(toggle("saodg.display.team", ClientOptions.TEAM.get()));
        }), 3);
        row(new PreferenceSlider("saodg.display.scale", ClientOptions.SCALE, .5, 2), 4);
        row(new PreferenceSlider("saodg.display.horizontal", ClientOptions.X, 0, 1), 5);
        row(new PreferenceSlider("saodg.display.vertical", ClientOptions.Y, 0, 1), 6);
        int buttonWidth = (panelWidth - 28) / 2;
        addRenderableWidget(new SaoButton(left + 12, top + panelHeight - 28, buttonWidth, 20, Component.translatable("saodg.display.reset"), button -> {
            ClientOptions.HUD.set(ClientOptions.HUD.getDefault()); ClientOptions.MINIMAP.set(ClientOptions.MINIMAP.getDefault());
            ClientOptions.TEAM.set(ClientOptions.TEAM.getDefault());
            ClientOptions.SCALE.set(ClientOptions.SCALE.getDefault()); ClientOptions.MAP_SIZE.set(ClientOptions.MAP_SIZE.getDefault());
            ClientOptions.X.set(ClientOptions.X.getDefault()); ClientOptions.Y.set(ClientOptions.Y.getDefault());
            rowScroll = 0; rebuildWidgets();
        }, Role.PLAIN));
        addRenderableWidget(new SaoButton(left + 16 + buttonWidth, top + panelHeight - 28, buttonWidth, 20, Component.translatable("gui.done"), button -> onClose(), Role.DONE));
    }

    private SaoButton sao(Component message, Button.OnPress press) { return new SaoButton(left + 12, 0, panelWidth - 24, 20, message, press, Role.PLAIN); }
    private void row(AbstractWidget widget, int index) {
        widget.setY(top + 35 + (index - rowScroll) * 23);
        widget.visible = index >= rowScroll && index < rowScroll + visibleRows;
        widget.active = widget.visible; addRenderableWidget(widget);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.SCROLL, mouseX, mouseY, 0, delta, 0, 0, 0, (char) 0))) { return true; }
        if (visibleRows < ROWS && mouseX >= left && mouseX < left + panelWidth && mouseY >= top && mouseY < top + panelHeight && delta != 0) {
            rowScroll = Math.max(0, Math.min(ROWS - visibleRows, rowScroll + (delta > 0 ? -1 : 1))); rebuildWidgets(); return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private static Component toggle(String key, boolean enabled) {
        return Component.translatable(key, Component.translatable(enabled ? "options.on" : "options.off"));
    }

    public cn.saodg.client.view.UiModels.Display uiModel() {
        return new cn.saodg.client.view.UiModels.Display(cn.saodg.client.view.ClientUi.read(), rowScroll, visibleRows);
    }
    /** Call after programmatic preference actions to refresh the existing captions/slider handles. */
    public void uiRefresh() { rebuildWidgets(); }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { ui.removed(); ClientOptions.SPEC.save(); }
    @Override public void onClose() { if (minecraft != null) { minecraft.setScreen(parent); } }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (ui.render(graphics, mouseX, mouseY, partialTick)) { return; }
        palette = SaodgTheme.palette(); hint = null; long now = net.minecraft.Util.getMillis(); if (opened == 0) { opened = now; }
        if (minecraft != null && minecraft.level != null) { var scrim = new GuiSurface(graphics); SaoPainter.backdrop(scrim, palette, width, height, SaoPainter.fadeIn(now - opened)); scrim.flush(); }
        else { renderBackground(graphics); }
        var layout = new HudSettingsLayout(width, height); var surface = new GuiSurface(graphics);
        SaoPainter.window(surface, palette, left, top, panelWidth, panelHeight, layout.header(), layout.footer()); surface.flush();
        var heading = title.getVisualOrderText();
        graphics.drawString(font, heading, left + panelWidth / 2 - font.width(heading) / 2, top + 11, palette.title(), false);
        if (layout.showHint()) {
            int line = 0;
            for (var part : font.split(Component.translatable("saodg.display.local_hint"), panelWidth - 24)) { graphics.drawString(font, part, left + 12, layout.hintY() + line++ * 9, palette.muted(), false); }
        }
        if (visibleRows < ROWS && panelHeight >= 76) { graphics.drawString(font, Component.translatable("saodg.display.scroll", rowScroll + 1, rowScroll + visibleRows), left + 12, top + 24, palette.muted(), false); }
        super.render(graphics, mouseX, mouseY, partialTick);
        if (hint != null) { SaoHint.render(graphics, hint, mouseX, mouseY); hint = null; }
    }
    @Override public void setTooltipForNextRenderPass(java.util.List<net.minecraft.util.FormattedCharSequence> lines,
                                                      net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner positioner, boolean focused) {
        if (hint == null || focused) { hint = lines; }
    }

    private final class PreferenceSlider extends AbstractSliderButton {
        private final String key;
        private final ForgeConfigSpec.DoubleValue preference;
        private final double minimum, maximum;
        PreferenceSlider(String key, ForgeConfigSpec.DoubleValue preference, double minimum, double maximum) {
            super(left + 12, 0, panelWidth - 24, 20, Component.empty(), (preference.get() - minimum) / (maximum - minimum));
            this.key = key; this.preference = preference; this.minimum = minimum; this.maximum = maximum; updateMessage();
        }
        @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            var surface = new GuiSurface(graphics);
            boolean keyboard = isFocused() && minecraft != null && minecraft.getLastInputType().isKeyboard();
            SaoPainter.slider(surface, SaodgTheme.palette(), getX(), getY(), width, height, getMessage().getString(), (float) value, active, isHovered, keyboard);
            surface.flush();
        }
        @Override protected void updateMessage() { setMessage(Component.translatable(key, (int) Math.round(preference.get() * 100))); }
        @Override protected void applyValue() {
            preference.set(Math.round((minimum + value * (maximum - minimum)) * 100) / 100.0); updateMessage();
        }
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.CLICK, x, y, 0, 0, button, 0, 0, (char) 0))) { return true; }
        return super.mouseClicked(x, y, button);
    }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.RELEASE, x, y, 0, 0, button, 0, 0, (char) 0))) { return true; }
        return super.mouseReleased(x, y, button);
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.DRAG, x, y, dx, dy, button, 0, 0, (char) 0))) { return true; }
        return super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.KEY, 0, 0, 0, 0, key, scan, modifiers, (char) 0))) { return true; }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.KEY_RELEASE, 0, 0, 0, 0, key, scan, modifiers, (char) 0))) { return true; }
        return super.keyReleased(key, scan, modifiers);
    }
    @Override public boolean charTyped(char character, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.CHARACTER, 0, 0, 0, 0, 0, 0, modifiers, character))) { return true; }
        return super.charTyped(character, modifiers);
    }
    @Override public void mouseMoved(double x, double y) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.MOVE, x, y, 0, 0, 0, 0, 0, (char) 0))) { return; }
        super.mouseMoved(x, y);
    }
}
