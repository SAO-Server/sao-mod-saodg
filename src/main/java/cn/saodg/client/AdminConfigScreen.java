package cn.saodg.client;

import cn.saodg.domain.config.ConfigValueRules;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import java.util.*;

/** Staged editor: category changes and scrolling preserve drafts; only Save sends a transaction. */
public final class AdminConfigScreen extends Screen {
    private final cn.saodg.client.view.ScreenUi ui = new cn.saodg.client.view.ScreenUi(this, cn.saodg.client.view.ScreenUi.Surface.ADMIN, this::uiModel);
    public cn.saodg.client.view.UiControls uiControls() { return ui.controls(); }
    public CompoundTag serverView() { return data.copy(); }
    public String statusKey() { return status; }
    private int tabExtra;
    private static final List<String> GROUPS = List.of("runtime", "performance", "interaction", "rewards", "return", "integration", "difficulty", "events", "display");
    private final Screen parent;
    private CompoundTag data;
    private final Map<String, String> drafts = new LinkedHashMap<>();
    private final List<AbstractWidget> editWidgets = new ArrayList<>();
    private String group = "runtime", status = "";
    private int scroll, visibleRows, left, top, panelWidth, panelHeight;
    private boolean confirmClose, confirmRefresh;
    private Button save, refresh, defaults;
    public AdminConfigScreen(CompoundTag data, Screen parent) {
        super(Component.translatable("saodg.config.title")); this.parent = parent; this.data = data.copy(); status = data.getString("status");
    }
    public void status(String key) { status = key; }
    public void accept(CompoundTag next, boolean replace) {
        status = next.getString("status");
        if (replace || !next.getBoolean("permitted")) { data = next.copy(); drafts.clear(); confirmClose = false; confirmRefresh = false; }
        else { data.putBoolean("busy", next.getBoolean("busy")); }
        rebuildWidgets();
    }
    private List<CompoundTag> entries() {
        var result = new ArrayList<CompoundTag>();
        for (var entry : data.getList("entries", Tag.TAG_COMPOUND)) {
            var value = (CompoundTag) entry; if (value.getString("group").equals(group)) { result.add(value); }
        }
        return result;
    }
    private boolean editable(CompoundTag entry) {
        return data.getBoolean("permitted") && !(data.getBoolean("busy") && entry.getString("effect").equals("IDLE"));
    }
    private String value(CompoundTag entry) { return drafts.getOrDefault(entry.getString("key"), entry.getString("value")); }
    private void edit(CompoundTag entry, String text) {
        String key = entry.getString("key");
        if (text.equals(entry.getString("value"))) { drafts.remove(key); } else { drafts.put(key, text); }
        confirmClose = false; confirmRefresh = false; status = "";
    }
    private List<String> choices(CompoundTag entry) {
        return entry.getList("choices", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
    }
    private boolean valid(CompoundTag entry, String text) {
        try { ConfigValueRules.parse(ConfigValueRules.Kind.valueOf(entry.getString("kind")), text, entry.getDouble("minimum"), entry.getDouble("maximum"), choices(entry)); return true; }
        catch (RuntimeException error) { return false; }
    }
    private boolean allValid() {
        for (var raw : data.getList("entries", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) raw; if (!valid(entry, value(entry))) { return false; }
        }
        return true;
    }
    private boolean blockedDraft() {
        for (var raw : data.getList("entries", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) raw;
            if (drafts.containsKey(entry.getString("key")) && !editable(entry)) { return true; }
        }
        return false;
    }
    @Override protected void init() {
        font = cn.saodg.client.ui.type.SaoType.screen(font, ui);
        editWidgets.clear();
        panelWidth = Math.min(680, width - 16); panelHeight = Math.min(410, height - 16);
        left = (width - panelWidth) / 2; top = (height - panelHeight) / 2;
        int perRow = Math.max(1, Math.min(GROUPS.size(), (panelWidth - 24) / 48));
        int tabWidth = (panelWidth - 24) / perRow;
        tabExtra = ((GROUPS.size() + perRow - 1) / perRow - 1) * 22;
        for (int i = 0; i < GROUPS.size(); i++) {
            String category = GROUPS.get(i);
            var button = addRenderableWidget(Button.builder(Component.translatable("saodg.config.group." + category), ignored -> {
                if (category.equals("display")) { minecraft.setScreen(new HudSettingsScreen(this)); return; }
                group = category; scroll = 0; rebuildWidgets();
            }).bounds(left + 12 + (i % perRow) * tabWidth, top + 46 + (i / perRow) * 22, tabWidth - 3, 20).build()); button.active = !group.equals(category);
        }
        var rows = entries(); visibleRows = Math.max(1, (panelHeight - 145 - tabExtra) / (ui.installed() && width < 540 ? 54 : 36));
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows)));
        for (int i = scroll; i < Math.min(rows.size(), scroll + visibleRows); i++) {
            var entry = rows.get(i); int y = top + 76 + tabExtra + (i - scroll) * 36;
            int fieldX = left + panelWidth - 151, fieldWidth = 106;
            AbstractWidget widget;
            if (entry.getString("kind").equals("BOOLEAN") || entry.getString("kind").equals("ENUM")) {
                widget = Button.builder(valueLabel(entry), button -> {
                    if (entry.getString("kind").equals("BOOLEAN")) { edit(entry, Boolean.toString(!Boolean.parseBoolean(value(entry)))); }
                    else { var options = choices(entry); edit(entry, options.get((options.indexOf(value(entry)) + 1) % options.size())); }
                    button.setMessage(valueLabel(entry));
                }).bounds(fieldX, y, fieldWidth, 20).build();
            } else {
                var field = new EditBox(font, fieldX, y, fieldWidth, 20, Component.translatable("saodg.config.setting." + entry.getString("key")));
                field.setMaxLength(64); field.setValue(value(entry));
                field.setResponder(text -> { edit(entry, text); field.setTextColor(valid(entry, text) ? 0xE4F7FF : 0xFF7979); });
                field.setTextColor(valid(entry, value(entry)) ? 0xE4F7FF : 0xFF7979); widget = field;
            }
            widget.active = editable(entry); widget.setTooltip(Tooltip.create(help(entry))); addRenderableWidget(widget); editWidgets.add(widget);
            var reset = addRenderableWidget(Button.builder(Component.translatable("saodg.config.reset"), button -> { edit(entry, entry.getString("default")); rebuildWidgets(); })
                    .bounds(left + panelWidth - 39, y, 26, 20).build()); reset.setTooltip(Tooltip.create(Component.translatable("saodg.config.default", entry.getString("default"))));
            reset.active = editable(entry); editWidgets.add(reset);
        }
        int buttonWidth = (panelWidth - 36) / 4, y = top + panelHeight - 29;
        save = addRenderableWidget(Button.builder(Component.translatable("saodg.config.save", drafts.size()), button -> {
            if (!drafts.isEmpty() && allValid() && !blockedDraft()) { AdminConfigClient.save(this, data.getString("revision"), Map.copyOf(drafts)); }
        }).bounds(left + 12, y, buttonWidth, 20).build());
        refresh = addRenderableWidget(Button.builder(Component.translatable("saodg.config.refresh"), button -> {
            if (!drafts.isEmpty() && !confirmRefresh) { confirmRefresh = true; status = "saodg.config.confirm_refresh"; return; }
            AdminConfigClient.refresh(this);
        }).bounds(left + 16 + buttonWidth, y, buttonWidth, 20).build());
        defaults = addRenderableWidget(Button.builder(Component.translatable("saodg.config.defaults"), button -> {
            entries().stream().filter(this::editable).forEach(entry -> edit(entry, entry.getString("default"))); rebuildWidgets();
        }).bounds(left + 20 + buttonWidth * 2, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose()).bounds(left + 24 + buttonWidth * 3, y, buttonWidth, 20).build());
    }
    private Component valueLabel(CompoundTag entry) {
        if (entry.getString("kind").equals("BOOLEAN")) { return Component.translatable(Boolean.parseBoolean(value(entry)) ? "options.on" : "options.off"); }
        return Component.translatable("saodg.config.enum." + value(entry));
    }
    private Component help(CompoundTag entry) {
        var result = Component.translatable("saodg.config.setting." + entry.getString("key")).copy()
                .append("\n").append(Component.translatable("saodg.config.help." + entry.getString("key")))
                .append("\n").append(Component.translatable("saodg.config.effect." + entry.getString("effect")))
                .append("\n").append(Component.translatable("saodg.config.default", entry.getString("default")));
        if (Set.of("INTEGER", "DECIMAL").contains(entry.getString("kind"))) {
            result.append("\n").append(Component.translatable("saodg.config.range", number(entry.getDouble("minimum")), number(entry.getDouble("maximum"))));
        }
        return result.append("\n").append(entry.getString("key"));
    }
    private static String number(double value) { return value == (long) value ? Long.toString((long) value) : Double.toString(value); }
    @Override public void tick() {
        boolean waiting = AdminConfigClient.waiting();
        save.setMessage(Component.translatable("saodg.config.save", drafts.size()));
        save.active = data.getBoolean("permitted") && !waiting && !drafts.isEmpty() && allValid() && !blockedDraft();
        refresh.active = !waiting && data.getBoolean("permitted"); defaults.active = !waiting && data.getBoolean("permitted");
        if (waiting) { editWidgets.forEach(widget -> widget.active = false); }
        else {
            // Response handling rebuilds the controls, restoring each entry's server-provided idle restriction.
            for (int i = 0; i < editWidgets.size(); i++) {
                int row = scroll + i / 2; var entries = entries();
                if (row < entries.size()) { editWidgets.get(i).active = editable(entries.get(row)); }
            }
        }
    }
    @Override public boolean mouseScrolled(double x, double y, double delta) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.SCROLL, x, y, 0, delta, 0, 0, 0, (char) 0))) { return true; }
        if (x >= left && x < left + panelWidth && y >= top + 70 && y < top + panelHeight - 65 && delta != 0) {
            int next = Math.max(0, Math.min(Math.max(0, entries().size() - visibleRows), scroll + (delta > 0 ? -1 : 1)));
            if (next != scroll) { scroll = next; rebuildWidgets(); } return true;
        }
        return super.mouseScrolled(x, y, delta);
    }
    public cn.saodg.client.view.UiModels.Admin uiModel() {
        return new cn.saodg.client.view.UiModels.Admin(cn.saodg.client.view.ClientUi.read(), new cn.saodg.client.view.UiData(data),
                GROUPS, group, drafts, status, scroll, visibleRows, AdminConfigClient.waiting(), allValid(), blockedDraft(), confirmClose, confirmRefresh);
    }

    @Override public void removed() { ui.removed(); super.removed(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (!drafts.isEmpty() && !confirmClose) { confirmClose = true; status = "saodg.config.confirm_close"; return; }
        if (minecraft != null) { minecraft.setScreen(parent); }
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (ui.render(graphics, mouseX, mouseY, partialTick)) { return; }
        renderBackground(graphics); graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF0111D2B);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xB55893AB);
        graphics.drawString(font, title, left + 12, top + 12, 0xEDFAFF);
        graphics.drawString(font, Component.translatable(data.getBoolean("busy") ? "saodg.config.busy_hint" : "saodg.config.idle_hint"), left + 12, top + 29, 0xA7BDCF);
        var entries = entries();
        CompoundTag hovered = null;
        for (int i = scroll; i < Math.min(entries.size(), scroll + visibleRows); i++) {
            var entry = entries.get(i); int y = top + 78 + tabExtra + (i - scroll) * 36; int labelWidth = panelWidth - 180;
            String label = Component.translatable("saodg.config.setting." + entry.getString("key")).getString();
            if (drafts.containsKey(entry.getString("key"))) { label = "• " + label; }
            graphics.drawString(font, font.plainSubstrByWidth(label, labelWidth), left + 14, y, editable(entry) ? 0xE1F2FA : 0x8995A3);
            graphics.drawString(font, Component.translatable("saodg.config.effect." + entry.getString("effect")), left + 14, y + 13, 0x819DB3);
            if (mouseX >= left + 10 && mouseX < left + panelWidth - 160 && mouseY >= y - 2 && mouseY < y + 28) {
                hovered = entry;
            }
        }
        String message = AdminConfigClient.waiting() ? "saodg.config.waiting" : !status.isEmpty() ? status : !allValid() ? "saodg.config.invalid" : drafts.isEmpty() ? "saodg.config.hint" : "saodg.config.unsaved";
        graphics.drawWordWrap(font, Component.translatable(message), left + 12, top + panelHeight - 59, panelWidth - 28,
                message.equals("saodg.config.saved") ? 0x8EE3AC : 0xBAD0E1);
        if (entries.size() > visibleRows) { graphics.drawString(font, (scroll + 1) + "–" + Math.min(entries.size(), scroll + visibleRows) + "/" + entries.size(), left + panelWidth - 65, top + 12, 0x8CA9BE); }
        super.render(graphics, mouseX, mouseY, partialTick);
        if (hovered != null) { graphics.renderTooltip(font, font.split(help(hovered), Math.min(330, width - 25)), mouseX, mouseY); }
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
