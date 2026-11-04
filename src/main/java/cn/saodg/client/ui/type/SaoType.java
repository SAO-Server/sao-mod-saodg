package cn.saodg.client.ui.type;

import cn.saodg.client.view.ScreenUi;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.network.chat.Style;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.function.Function;

/**
 * The windows' lettering: four sizes of the SAO face for what it has (Latin, figures, European punctuation) with the rounded
 * face for Chinese, chosen per character as the interface does. Sizes are the text heights the SAO windows use for the same
 * kind of label. A character neither face has comes from the game's own font set, on its own, so nothing goes missing.
 */
public final class SaoType {
    private SaoType() {}
    private static final float BODY_SIZE = 8 * 1.047F, TITLE_SIZE = 10 * 1.047F, SMALL_SIZE = 8, HUD_SCALE = .85F;
    private static boolean tried;
    private static OutlineFace face;
    private static SdfFace sao;
    private static SaoFont body, title, small, hud;
    private static Function<net.minecraft.resources.ResourceLocation, FontSet> gameFonts;

    private static boolean ready() {
        if (!tried) {
            tried = true;
            try (InputStream in = SaoType.class.getResourceAsStream("/assets/saodg/typeface/rounded-menu.bin")) {
                if (in == null) { throw new java.io.IOException("resource not found"); }
                face = OutlineFace.read(in);
            } catch (java.io.IOException | RuntimeException e) { LogUtils.getLogger().error("SAODG lettering could not be read; using the game font", e); }
            try (InputStream in = SaoType.class.getResourceAsStream("/assets/saodg/typeface/saoui.sdf")) {
                if (in == null) { throw new java.io.IOException("resource not found"); }
                sao = SdfFace.read(in);
            } catch (java.io.IOException | RuntimeException e) { LogUtils.getLogger().error("SAODG SAO lettering could not be read; Latin stays in the rounded face", e); }
        }
        return face != null;
    }
    private static Font make(float size, float metricFactor) { return new SaoFont(face, sao, SaoType::fallback, size, metricFactor); }
    private static Font game() { return Minecraft.getInstance().font; }

    /** Row labels, buttons, paragraphs: every label without a role of its own. */
    public static Font body() { if (!ready()) { return game(); } if (body == null) { body = (SaoFont) make(BODY_SIZE, 1); } return body; }
    /** A window's title. */
    public static Font title() { if (!ready()) { return game(); } if (title == null) { title = (SaoFont) make(TITLE_SIZE, 1); } return title; }
    /** Small print: map labels. */
    public static Font small() { if (!ready()) { return game(); } if (small == null) { small = (SaoFont) make(SMALL_SIZE, 1); } return small; }
    /**
     * The HUD card and notices. Their default pose scale is {@value #HUD_SCALE}, and this size keeps the same fourteen device
     * pixels the interface's card holds at GUI 2, and seven units above that. The layout does not follow the player's scale slider.
     */
    public static Font hud() {
        if (!ready()) { return game(); }
        float gui = (float) Minecraft.getInstance().getWindow().getGuiScale(), size = Math.min(BODY_SIZE, Math.max(7, 14 / (gui * HUD_SCALE)));
        if (hud == null || hudSize != size) { if (hud != null) { hud.closeAll(); } hud = (SaoFont) make(size, HUD_SCALE); hudSize = size; }
        return hud;
    }
    private static float hudSize;

    /** The font a host screen measures and draws with: ours while one of our painters owns it. */
    public static Font screen(Font current, ScreenUi ui) { return ui.installed() ? body() : current; }
    /** {@code current}'s heading size: the host's own native path keeps the font it has. */
    public static Font heading(Font current) { return current instanceof SaoFont ? title() : current; }

    private static FontSet fallback(int codePoint) {
        Font game = game();
        if (gameFonts == null) {
            for (Field field : Font.class.getDeclaredFields()) {
                if (field.getType() == Function.class) {
                    try { field.setAccessible(true); @SuppressWarnings("unchecked") var fonts = (Function<net.minecraft.resources.ResourceLocation, FontSet>) field.get(game); gameFonts = fonts; }
                    catch (ReflectiveOperationException | RuntimeException e) { throw new IllegalStateException("Font set field", e); }
                }
            }
            if (gameFonts == null) { throw new IllegalStateException("Font set field not found"); }
        }
        return gameFonts.apply(Style.DEFAULT_FONT);
    }
}
