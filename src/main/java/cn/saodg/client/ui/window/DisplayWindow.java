package cn.saodg.client.ui.window;

import cn.saodg.client.view.ScreenUi;
import cn.saodg.client.view.UiModels;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

/** 攻略显示设置: its toggles as switches, its sliders as amber tracks, its label, 恢复默认 at the foot's left, 完成 centred. */
final class DisplayWindow implements ScreenUi.Painter {
    private static final int ROW = 24;
    private final WindowKit.Motion motion = new WindowKit.Motion();

    /** "攻略 HUD：开" as label and value. */
    private static String[] split(String label) {
        int at = Math.max(label.indexOf('：'), label.indexOf(':'));
        return at <= 0 ? new String[] {label, ""} : new String[] {label.substring(0, at).strip(), label.substring(at + 1).strip()};
    }
    @Override public void render(ScreenUi.Frame frame, GuiGraphics g, int mx, int my, float partial) {
        var model = (UiModels.Display) frame.model(); var prefs = model.state().preferences();
        var kit = new WindowKit(g, motion); var board = new Board(frame, mx, my, 1);
        var rows = board.prefix("saodg.display.");
        var reset = rows.stream().filter(entry -> entry.key().equals("saodg.display.reset")).findFirst().orElse(null);
        rows.remove(reset); rows.removeIf(entry -> !entry.visible());
        var done = board.take("gui.done");
        int w = Math.min(WindowKit.SMALL_W, frame.width() - 2 * WindowKit.PAD), pad = WindowKit.PAD;
        var note = Component.translatable("saodg.display.local_hint");
        float need = WindowKit.HEAD + 6 + rows.size() * (ROW + 2) + kit.wrap(note, w - 2 * pad).size() * WindowKit.LINE + 4 + WindowKit.TAIL;
        boolean scrolling = model.visibleRows() < cn.saodg.client.HudSettingsLayout.ROWS; if (scrolling) { need += WindowKit.LINE; }
        int h = Math.min(frame.height() - 12, (int) Math.ceil(need)), x = (frame.width() - w) / 2, y = (frame.height() - h) / 2;
        kit.window(x, y, w, h, WindowKit.HEAD, WindowKit.TAIL);
        kit.title("hud", frame.host().getTitle(), x + pad, y, WindowKit.HEAD);
        float ry = y + WindowKit.HEAD + 6, left = x + pad, right = x + w - pad;
        for (var entry : rows) {
            boolean over = board.hot(left, ry, right - left, ROW), slider = entry.type().contains("PreferenceSlider") || board.widget(entry) instanceof AbstractSliderButton;
            kit.row(left, ry, right - left, ROW, over, entry.active());
            var parts = split(entry.label().getString()); float cy = ry + ROW / 2F;
            kit.text(parts[0], left + 7, WindowKit.mid(ry, ROW), kit.p.ink());
            if (slider) {
                float vw = kit.width(parts[1]), tr = right - 8 - vw - 8, tl = Math.max(left + 7 + kit.width(parts[0]) + 10, tr - 120);
                board.place(entry, tl - 4, ry, tr - tl + 8, ROW);
                kit.slider(tl, tr, cy, value(entry.key(), prefs), over, entry.active());
                kit.text(parts[1], right - 8 - vw, WindowKit.mid(ry, ROW), kit.p.muted());
            } else {
                board.place(entry, left, ry, right - left, ROW);
                kit.toggle(right - 8, cy, on(entry.key(), prefs), over, entry.active());
            }
            ry += ROW + 2;
        }
        kit.flush();
        if (scrolling) { kit.text(Component.translatable("saodg.display.scroll", model.scroll() + 1, model.scroll() + model.visibleRows()), left + 2, ry, kit.p.muted()); ry += WindowKit.LINE; }
        ry += 1 + kit.lines(note, left + 2, ry + 1, right - left - 2, kit.p.muted());
        float fy = y + h - WindowKit.TAIL + (WindowKit.TAIL - WindowKit.BUTTON) / 2F;
        if (reset != null) { board.plate(kit, reset, "refresh", left, fy, kit.plateWidth(reset.label(), "refresh"), WindowKit.BUTTON, false); }
        if (done != null) { float bw = Math.max(90, kit.plateWidth(done.label(), null)); board.plate(kit, done, null, x + (w - bw) / 2F, fy, bw, WindowKit.BUTTON, false); }
        float extra = right;
        for (var entry : board.rest()) { if (entry.visible()) { float bw = kit.plateWidth(entry.label(), null); board.control(kit, entry, null, extra - bw, fy, bw, WindowKit.BUTTON); extra -= bw + 4; } }
        board.finish(kit);
    }
    private static boolean on(String key, UiModels.Preferences prefs) {
        return switch (key) { case "saodg.display.hud" -> prefs.hud(); case "saodg.display.minimap" -> prefs.minimap(); case "saodg.display.team" -> prefs.team(); default -> false; };
    }
    private static float value(String key, UiModels.Preferences prefs) {
        return switch (key) {
            case "saodg.display.scale" -> (float) ((prefs.scale() - .5) / 1.5);
            case "saodg.display.map_size" -> (float) ((prefs.mapSize() - .75) / .5);
            case "saodg.display.horizontal" -> (float) prefs.x();
            case "saodg.display.vertical" -> (float) prefs.y();
            default -> 0;
        };
    }
}
