package cn.saodg.client.view;

import net.minecraft.client.gui.GuiGraphics;

/** Complete HUD+notice painter, disabled until explicitly registered. Native enemy world boxes remain separate. */
public final class HudUi {
    @FunctionalInterface public interface Painter {
        void render(UiModels.Hud model, GuiGraphics graphics, float partialTick, int width, int height);
    }
    private static Painter painter;
    private static String failure = "";
    public static void register(Painter next) { painter = next; failure = ""; }
    public static boolean installed() { return painter != null; }
    public static String failure() { return failure; }
    public static boolean render(UiModels.Hud model, GuiGraphics graphics, float partialTick, int width, int height) {
        if (painter == null) { return false; }
        try { painter.render(model, graphics, partialTick, width, height); return true; }
        catch (RuntimeException | LinkageError error) { failure = error.getClass().getSimpleName(); painter = null; return false; }
    }
    private HudUi() {}
}
