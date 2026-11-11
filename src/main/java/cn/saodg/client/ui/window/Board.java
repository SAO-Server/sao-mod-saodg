package cn.saodg.client.ui.window;

import cn.saodg.client.ui.SaoHint;
import cn.saodg.client.view.ScreenUi;
import cn.saodg.client.view.UiControls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The host's native widgets for this frame. Each page takes the ones it paints and puts the real widget under the
 * plate, so callbacks, guards, focus and tooltips stay the host's. Whatever no page took is painted in a spare row by
 * {@link #rest}: conditional and other mods' controls never go missing. Anything taken but off the view is parked.
 */
public final class Board {
    public final ScreenUi.Frame frame;
    public final float scale;
    private final Set<UiControls.Entry> taken = new HashSet<>();
    private final int mx, my;
    public float clipTop = -1e6F, clipBottom = 1e6F;
    private List<FormattedCharSequence> hint;

    public Board(ScreenUi.Frame frame, int mx, int my, float scale) { this.frame = frame; this.mx = mx; this.my = my; this.scale = scale <= 0 ? 1 : scale; }

    public UiControls.Entry take(String key) { return take(key, 0); }
    /** The {@code occurrence}-th untaken entry with this key; two controls with one caption stay two entries. */
    public UiControls.Entry take(String key, int occurrence) {
        for (var entry : frame.entries()) {
            if (!taken.contains(entry) && entry.key().equals(key) && occurrence-- == 0) { taken.add(entry); return entry; }
        }
        return null;
    }
    public UiControls.Entry first(String... keys) { for (String key : keys) { var entry = take(key); if (entry != null) { return entry; } } return null; }
    public List<UiControls.Entry> all(Predicate<UiControls.Entry> test) {
        var out = new ArrayList<UiControls.Entry>();
        for (var entry : frame.entries()) { if (!taken.contains(entry) && test.test(entry)) { taken.add(entry); out.add(entry); } }
        return out;
    }
    public List<UiControls.Entry> prefix(String prefix) { return all(entry -> entry.key().startsWith(prefix)); }
    public List<UiControls.Entry> rest() { return all(entry -> true); }

    public AbstractWidget widget(UiControls.Entry entry) {
        int order = 0;
        for (GuiEventListener child : frame.host().children()) {
            if (child instanceof AbstractWidget widget) { if (order++ == entry.order()) { return widget; } }
        }
        return null;
    }
    public boolean hot(float x, float y, float w, float h) { return WindowKit.inside(mx, my, x, y, w, h) && my >= clipTop && my < clipBottom; }
    /** The real widget at this place, and its hint under the pointer. */
    public void place(UiControls.Entry entry, float x, float y, float w, float h) {
        if (entry == null) { return; }
        if (y + h <= clipTop || y >= clipBottom) { park(entry); return; }
        frame.controls().place(entry.token(), Math.round(x / scale), Math.round(y / scale), Math.max(1, Math.round(w / scale)), Math.max(1, Math.round(h / scale)));
        if (entry.visible() && hot(x, y, w, h) && !entry.tooltip().isEmpty()) { hint = entry.tooltip(); }
    }
    public void park(UiControls.Entry entry) { if (entry != null) { frame.controls().place(entry.token(), -20000, -20000, Math.max(1, entry.width()), Math.max(1, entry.height())); } }
    public void hint(Component text) { hint = cn.saodg.client.ui.type.SaoType.body().split(text, 260); }
    public void hintLines(List<FormattedCharSequence> lines) { hint = lines; }

    /** Plate for one native control; {@code selected} is a state the page knows (the chosen difficulty, say). */
    public void plate(WindowKit kit, UiControls.Entry entry, String icon, float x, float y, float w, float h, boolean selected) {
        if (entry == null) { return; }
        place(entry, x, y, w, h);
        if (y + h <= clipTop || y >= clipBottom) { return; }
        boolean over = hot(x, y, w, h);
        kit.plate(entry.label(), icon, x, y, w, h, selected || entry.active() && (over || entry.focused()), entry.active() || selected, over && entry.active() && pressed());
    }
    private static boolean pressed() { return Minecraft.getInstance().mouseHandler.isLeftPressed(); }
    public float width(WindowKit kit, UiControls.Entry entry, String icon) { return entry == null ? 0 : kit.plateWidth(entry.label(), icon); }

    /** A wrapping row of plates from {@code x}; returns its height. Use {@link #measure} first to pin it. */
    public float row(WindowKit kit, List<UiControls.Entry> entries, java.util.function.Function<UiControls.Entry, String> icon, float x, float y, float width) {
        float at = 0, rowY = 0;
        for (var entry : entries) {
            if (entry == null) { continue; }
            float w = Math.min(width, kit.plateWidth(entry.label(), icon.apply(entry)));
            if (at > 0 && at + w > width) { at = 0; rowY += WindowKit.BUTTON + 4; }
            control(kit, entry, icon.apply(entry), x + at, y + rowY, w, WindowKit.BUTTON);
            at += w + 4;
        }
        return rowY + WindowKit.BUTTON;
    }
    public float measure(WindowKit kit, List<UiControls.Entry> entries, java.util.function.Function<UiControls.Entry, String> icon, float width) {
        float at = 0, rowY = 0; boolean any = false;
        for (var entry : entries) {
            if (entry == null) { continue; }
            any = true; float w = Math.min(width, kit.plateWidth(entry.label(), icon.apply(entry)));
            if (at > 0 && at + w > width) { at = 0; rowY += WindowKit.BUTTON + 4; }
            at += w + 4;
        }
        return any ? rowY + WindowKit.BUTTON : 0;
    }
    /** A native button gets a plate; a foreign slider or field keeps its own look at our place. */
    public void control(WindowKit kit, UiControls.Entry entry, String icon, float x, float y, float w, float h) {
        var widget = widget(entry);
        if (widget == null || widget instanceof AbstractButton) { plate(kit, entry, icon, x, y, w, h, false); return; }
        place(entry, x, y, w, h); kit.flush(); widget.render(kit.g, mx, my, 0);
    }
    /** Hints last, above everything; the host's EditBox keeps its own text. */
    public void finish(WindowKit kit) { kit.flush(); if (hint != null) { SaoHint.render(kit.g, hint, mx, my); } }
    public static void plainField(AbstractWidget widget) { if (widget instanceof EditBox box) { box.setBordered(false); } }
}
