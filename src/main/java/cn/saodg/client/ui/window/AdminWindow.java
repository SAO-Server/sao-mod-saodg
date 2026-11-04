package cn.saodg.client.ui.window;

import cn.saodg.client.AdminConfigScreen;
import cn.saodg.client.view.ScreenUi;
import cn.saodg.client.view.UiControls.Entry;
import cn.saodg.client.view.UiData;
import cn.saodg.client.view.UiModels;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;

/**
 * 服务器配置: its categories as the rail, its settings as form rows (switch, selector, field, 默认), its status beside
 * 保存 / 重新加载 / 本分类默认值, 完成 centred at the foot. Drafts, validation, confirmations and the save transaction stay the host's.
 */
final class AdminWindow implements ScreenUi.Painter {
    private static final int RAIL = 112, ROW = 30;
    private final WindowKit.Motion motion = new WindowKit.Motion();
    private final AdminConfigScreen host;
    private boolean forwarding;
    AdminWindow(Screen host) { this.host = (AdminConfigScreen) host; }
    private static Component tr(String key, Object... args) { return Component.translatable(key, args); }

    @Override public void render(ScreenUi.Frame frame, GuiGraphics g, int mx, int my, float partial) {
        var model = (UiModels.Admin) frame.model();
        var kit = new WindowKit(g, motion); var board = new Board(frame, mx, my, 1);
        int w = Math.min(WindowKit.LARGE_W, frame.width() - 2 * WindowKit.PAD), pad = WindowKit.PAD;
        var groups = board.prefix("saodg.config.group.");
        var save = board.prefix("saodg.config.save"); var refresh = board.take("saodg.config.refresh"); var defaults = board.take("saodg.config.defaults"); var done = board.take("gui.done");
        var fields = board.rest();
        var rows = new ArrayList<UiData>();
        for (var entry : model.schema().rows("entries")) { if (entry.text("group").equals(model.group())) { rows.add(entry); } }
        int visible = Math.min(model.visibleRows(), Math.max(0, rows.size() - model.scroll()));
        int h = Math.min(frame.height() - 12, Math.max(WindowKit.TALL_H, WindowKit.HEAD + WindowKit.TAIL + 34 + model.visibleRows() * (ROW + 2)));
        int x = (frame.width() - w) / 2, y = (frame.height() - h) / 2;
        kit.window(x, y, w, h, WindowKit.HEAD, WindowKit.TAIL);
        kit.title("settings", frame.host().getTitle(), x + pad, y, WindowKit.HEAD);
        String idle = tr(model.schema().flag("busy") ? "saodg.config.busy_hint" : "saodg.config.idle_hint").getString();
        float hintX = x + pad + 19 + kit.titleWidth(frame.host().getTitle()) + 8;
        kit.fit(idle, hintX, WindowKit.mid(y, WindowKit.HEAD), x + w - pad - hintX - 40, kit.p.muted());
        if (rows.size() > model.visibleRows()) {
            String count = (model.scroll() + 1) + "–" + Math.min(rows.size(), model.scroll() + model.visibleRows()) + "/" + rows.size();
            kit.text(count, x + w - pad - kit.width(count), WindowKit.mid(y, WindowKit.HEAD), kit.p.muted());
        }
        int top = y + WindowKit.HEAD + 5, bottom = y + h - WindowKit.TAIL - 4, cx = x + 2 * pad + RAIL, cw = w - 3 * pad - RAIL;
        float ry = top;
        for (var entry : groups) {
            boolean open = !entry.active(), over = board.hot(x + pad, ry, RAIL, 24);
            board.place(entry, x + pad, ry, RAIL, 24);
            kit.s.fill(x + pad, ry, x + pad + RAIL, ry + 24, open ? kit.p.amber() : over ? WindowKit.AMBER_DOWN : kit.plate);
            kit.badge(entry.key().endsWith(".events") ? "exit" : entry.key().endsWith(".display") ? "hud" : "settings", x + pad + 12, ry + 12, 6.2F, open);
            kit.fit(entry.label().getString(), x + pad + 24, WindowKit.mid(ry, 24), RAIL - 28, open || over ? WindowKit.AMBER_INK : WindowKit.PLATE_INK);
            ry += 26;
        }
        kit.s.fill(cx - pad / 2F, top, cx - pad / 2F + .7F, bottom, 0x909B9B99);
        // Status beside the actions: text left, buttons right, on one row.
        var actions = new ArrayList<Entry>(save); if (refresh != null) { actions.add(refresh); } if (defaults != null) { actions.add(defaults); }
        float actionsW = -4; for (var entry : actions) { actionsW += kit.plateWidth(entry.label(), null) + 4; }
        float barY = bottom - WindowKit.BUTTON, ax = cx + cw - actionsW;
        for (var entry : actions) { float bw = kit.plateWidth(entry.label(), null); board.plate(kit, entry, null, ax, barY, bw, WindowKit.BUTTON, false); ax += bw + 4; }
        String message = model.waiting() ? "saodg.config.waiting" : !model.status().isEmpty() ? model.status() : !model.valid() ? "saodg.config.invalid" : model.drafts().isEmpty() ? "saodg.config.hint" : "saodg.config.unsaved";
        var lines = kit.wrap(tr(message), cw - actionsW - 8);
        float ly = barY + (WindowKit.BUTTON - lines.size() * WindowKit.LINE) / 2F + 2;
        for (var line : lines) { kit.text(line, cx, ly, message.equals("saodg.config.saved") ? kit.p.text(0x8EE3AC) : kit.p.muted()); ly += WindowKit.LINE; }
        // Rows: the host's field or button, then its 默认, in the order it dealt them.
        float y0 = top; int pair = 0;
        for (int i = 0; i < visible; i++) {
            var entry = rows.get(model.scroll() + i);
            Entry field = pair < fields.size() ? fields.get(pair++) : null, reset = pair < fields.size() ? fields.get(pair++) : null;
            row(kit, board, g, mx, my, entry, field, reset, model, cx, y0, cw);
            y0 += ROW + 2;
        }
        for (int i = pair; i < fields.size(); i++) { board.park(fields.get(i)); }
        float fy = y + h - WindowKit.TAIL + (WindowKit.TAIL - WindowKit.BUTTON) / 2F;
        if (done != null) { float bw = Math.max(90, kit.plateWidth(done.label(), null)); board.plate(kit, done, null, x + (w - bw) / 2F, fy, bw, WindowKit.BUTTON, false); }
        board.finish(kit);
    }
    private void row(WindowKit kit, Board board, GuiGraphics g, int mx, int my, UiData entry, Entry field, Entry reset, UiModels.Admin model, float x, float y, float w) {
        String key = entry.text("key"), kind = entry.text("kind"); boolean editable = field != null && field.active();
        boolean over = board.hot(x, y, w, ROW);
        kit.row(x, y, w, ROW, over, true);
        String label = tr("saodg.config.setting." + key).getString(); if (model.drafts().containsKey(key)) { label = "• " + label; }
        float room = w - 176;
        kit.fit(label, x + 7, y + 5, room, editable ? kit.p.ink() : kit.p.muted());
        kit.fit(tr("saodg.config.effect." + entry.text("effect")).getString(), x + 7, y + 17, room, kit.p.muted());
        float resetW = 34, fieldW = 118, rx = x + w - 6 - resetW, fx = rx - 4 - fieldW, cy = y + ROW / 2F;
        if (reset != null) { board.plate(kit, reset, null, rx, y + 6, resetW, 18, false); }
        if (field == null) { return; }
        String value = model.drafts().getOrDefault(key, entry.text("value"));
        if (kind.equals("BOOLEAN")) {
            board.place(field, fx, y + 4, fieldW, 22);
            kit.toggle(fx + fieldW, cy, Boolean.parseBoolean(value), board.hot(fx, y + 4, fieldW, 22), editable);
        } else if (kind.equals("ENUM")) {
            board.plate(kit, field, "next", fx, y + 6, fieldW, 18, false);
        } else {
            kit.well(fx, y + 6, fieldW, 18, field.focused(), editable); kit.flush();
            board.place(field, fx + 5, y + 11, fieldW - 8, 12);
            if (board.widget(field) instanceof EditBox box) { box.setBordered(false); box.render(g, mx, my, 0); }
        }
        if (over && !field.tooltip().isEmpty()) { board.hintLines(field.tooltip()); }
    }
    @Override public boolean input(ScreenUi.Frame frame, ScreenUi.Input input) {
        if (input.event() != ScreenUi.Event.SCROLL || forwarding) { return false; }
        forwarding = true;
        try { host.mouseScrolled(host.width / 2F, host.height / 2F, input.dy()); } finally { forwarding = false; }
        return true;
    }
}
