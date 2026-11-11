package cn.saodg.client.view;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/** Optional painter seam. Empty by default; no replacement screen, packet, layout, asset or dependency. Client thread only. */
public final class ScreenUi {
    public enum Surface { DUNGEON, REWARD_CHEST, DISPLAY, ADMIN }
    public enum Event { CLICK, RELEASE, DRAG, SCROLL, MOVE, KEY, KEY_RELEASE, CHARACTER }
    public record Input(Event event, double x, double y, double dx, double dy, int button, int scan, int modifiers, char character) {}
    public record Frame(Screen host, UiModels.ScreenModel model, UiControls controls, java.util.List<UiControls.Entry> entries,
                        int width, int height, long now) {
        public Frame { entries = java.util.List.copyOf(entries); }
    }
    public interface Painter {
        /** Draw the complete screen, including all entries/hints. Called from its first rendered frame, also after resize. */
        void render(Frame frame, GuiGraphics graphics, int mouseX, int mouseY, float partialTick);
        /** True consumes; false preserves native widget/keyboard handling. Coordinates are GUI screen coordinates. */
        default boolean input(Frame frame, Input input) { return false; }
        default void removed() {}
    }
    private static final Map<Surface, Function<Screen, Painter>> FACTORIES = new EnumMap<>(Surface.class);
    private static final Map<Surface, String> FAILURES = new EnumMap<>(Surface.class);
    private final Screen host;
    private final Surface surface;
    private final Supplier<? extends UiModels.ScreenModel> model;
    private final UiControls controls;
    private Function<Screen, Painter> factory;
    private Painter painter;
    private boolean failed;
    public ScreenUi(Screen host, Surface surface, Supplier<? extends UiModels.ScreenModel> model) {
        this.host = host; this.surface = surface; this.model = model; controls = new UiControls(host);
    }
    public static void register(Surface surface, Function<Screen, Painter> factory) {
        if (factory == null) { FACTORIES.remove(surface); } else { FACTORIES.put(surface, factory); }
        FAILURES.remove(surface);
    }
    /** Whether a painter owns this surface, for another screen layer to step aside. */
    public static boolean registered(Surface surface) { return FACTORIES.containsKey(surface); }
    public static Map<Surface, String> failures() { return Map.copyOf(FAILURES); }
    public UiControls controls() { return controls; }
    public boolean installed() { return !failed && FACTORIES.containsKey(surface); }
    private Frame frame() {
        return new Frame(host, model.get(), controls, controls.read(), host.width, host.height, net.minecraft.Util.getMillis());
    }
    public boolean render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!installed()) { return false; }
        try {
            var next = FACTORIES.get(surface);
            if (next != factory) { removed(); factory = next; painter = next.apply(host); }
            if (painter == null) { return false; }
            painter.render(frame(), graphics, mouseX, mouseY, partialTick); return true;
        } catch (RuntimeException | LinkageError error) { fail(error); return false; }
    }
    public boolean input(Input input) {
        if (!installed() || painter == null) { return false; }
        try { return painter.input(frame(), input); }
        catch (RuntimeException | LinkageError error) { fail(error); return false; }
    }
    public void removed() {
        if (painter != null) {
            try { painter.removed(); } catch (RuntimeException | LinkageError error) { fail(error); }
        }
        painter = null; factory = null;
    }
    private void fail(Throwable error) {
        failed = true; FAILURES.put(surface, error.getClass().getSimpleName()); painter = null;
    }
}
