package cn.saodg.client.view;

import cn.saodg.client.ClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Native controls, in native order; duplicate captions are distinct tokens, never merged by translation key. */
public final class UiControls {
    public record Token(long owner, long identity, long generation) {}
    public record Entry(Token token, int order, String key, Component label, String type,
                        boolean active, boolean visible, boolean focused, int x, int y, int width, int height,
                        String text, List<FormattedCharSequence> tooltip) {
        public Entry { label = UiTextCopy.copy(label); tooltip = List.copyOf(tooltip); }
        @Override public Component label() { return UiTextCopy.copy(label); }
    }
    private static long owners;
    private final long owner = ++owners;
    private final Screen screen;
    private final IdentityHashMap<AbstractWidget, Long> identities = new IdentityHashMap<>();
    private long sequence;
    private boolean dispatching;
    public UiControls(Screen screen) { this.screen = screen; }
    private List<AbstractWidget> widgets() {
        var result = new ArrayList<AbstractWidget>();
        collect(screen.children(), result);
        return result;
    }
    private static void collect(List<? extends GuiEventListener> children, List<AbstractWidget> result) {
        for (var child : children) {
            if (child instanceof AbstractWidget widget) { result.add(widget); }
            if (child instanceof ContainerEventHandler container) { collect(container.children(), result); }
        }
    }
    public List<Entry> read() {
        var widgets = widgets(); identities.keySet().retainAll(widgets);
        var result = new ArrayList<Entry>();
        for (var widget : widgets) {
            long identity = identities.computeIfAbsent(widget, ignored -> ++sequence);
            String key = widget.getMessage().getContents() instanceof TranslatableContents t ? t.getKey() : "";
            var tooltip = widget.getTooltip();
            result.add(new Entry(new Token(owner, identity, ClientState.generation()), result.size(), key, widget.getMessage(),
                    widget.getClass().getName(), widget.active, widget.visible, widget.isFocused(),
                    widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight(),
                    widget instanceof EditBox edit ? edit.getValue() : "",
                    tooltip == null ? List.of() : tooltip.toCharSequence(Minecraft.getInstance())));
        }
        return List.copyOf(result);
    }
    private AbstractWidget current(Token token) {
        if (token == null || token.owner() != owner || token.generation() != ClientState.generation() || Minecraft.getInstance().screen != screen) { return null; }
        // Sync pending/permissions/confirmation contexts before testing the identity. A rebuilt control invalidates its token.
        screen.tick();
        if (token.generation() != ClientState.generation()) { return null; }
        for (var widget : widgets()) {
            if (identities.getOrDefault(widget, -1L) == token.identity() && reachable(widget, screen.children(), true)) { return widget; }
        }
        return null;
    }
    private static boolean reachable(AbstractWidget target, List<? extends GuiEventListener> children, boolean allowed) {
        for (var child : children) {
            boolean next = allowed && (!(child instanceof AbstractWidget widget) || widget.active && widget.visible);
            if (child == target) { return next; }
            if (child instanceof ContainerEventHandler container && reachable(target, container.children(), next)) { return true; }
        }
        return false;
    }
    /** Calls exactly the existing callback. Success means dispatched, never server acceptance. */
    public boolean press(Token token) {
        if (dispatching) { return false; }
        var widget = current(token);
        if (!(widget instanceof AbstractButton button)) { return false; }
        try {
            dispatching = true;
            boolean accepted = button.mouseClicked(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0, 0);
            if (accepted) { button.mouseReleased(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0, 0); }
            return accepted;
        }
        finally { dispatching = false; }
    }
    /** Uses the original EditBox validator/responder; no direct draft or packet mutation. */
    public boolean text(Token token, String value) {
        var widget = current(token);
        if (!(widget instanceof EditBox edit) || value == null) { return false; }
        edit.setValue(value); return true;
    }
    /** Frontend layout may move the actual native hit target, in its host's logical coordinate system. */
    public boolean place(Token token, int x, int y, int width) {
        // Placement must also allow disabled controls (they still need to be drawn and keep their hints).
        if (token == null || token.owner() != owner || token.generation() != ClientState.generation() || width < 1) { return false; }
        for (var widget : widgets()) {
            if (identities.getOrDefault(widget, -1L) == token.identity()) {
                widget.setX(x); widget.setY(y); widget.setWidth(width); return true;
            }
        }
        return false;
    }
    /** As above, with the hit box's height: the plate painted for a control and its hit target stay the same rectangle. */
    public boolean place(Token token, int x, int y, int width, int height) {
        if (height < 1 || !place(token, x, y, width)) { return false; }
        for (var widget : widgets()) { if (identities.getOrDefault(widget, -1L) == token.identity()) { widget.setHeight(height); return true; } }
        return false;
    }
}
