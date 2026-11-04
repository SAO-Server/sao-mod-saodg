package cn.saodg.client.ui.type;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * The game's Font on {@link SaoFontSet}: measuring, wrapping, styles, EditBox and tooltips all work unchanged. Text drawn
 * under a scaled pose is handed to a sibling rasterised for that scale, with the same advances, so it stays sharp.
 */
final class SaoFont extends Font {
    private static final int SIBLINGS = 6;
    private final SaoFontSet set;
    private final OutlineFace face;
    private final Function<Integer, FontSet> fallback;
    private final float size, metricFactor;
    private final Map<Integer, SaoFont> siblings = new LinkedHashMap<>(8, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, SaoFont> eldest) {
            if (size() <= SIBLINGS) { return false; }
            eldest.getValue().set.close(); return true;
        }
    };

    SaoFont(OutlineFace face, Function<Integer, FontSet> fallback, float size, float metricFactor) { this(new SaoFontSet(face, fallback, size, metricFactor, 0), face, fallback, size, metricFactor); }
    private SaoFont(SaoFontSet set, OutlineFace face, Function<Integer, FontSet> fallback, float size, float metricFactor) {
        super(ignored -> set, false);
        this.set = set; this.face = face; this.fallback = fallback; this.size = size; this.metricFactor = metricFactor;
    }

    void closeAll() { set.close(); for (SaoFont sibling : siblings.values()) { sibling.set.close(); } siblings.clear(); }

    private SaoFont pick(Matrix4f m) {
        float own = set.rasterScale(), device = (float) Math.sqrt(Math.abs(m.m00() * m.m11() - m.m01() * m.m10())) * (float) Minecraft.getInstance().getWindow().getGuiScale();
        if (!(device > .25F) || device > 16 || Math.abs(device / own - 1) < .02F) { return this; }
        int key = Math.round(device * 16);
        SaoFont sibling = siblings.get(key);
        if (sibling == null) {
            sibling = new SaoFont(new SaoFontSet(face, fallback, size, metricFactor, key / 16F), face, fallback, size, metricFactor);
            siblings.put(key, sibling);
        }
        return sibling;
    }

    @Override public int drawInBatch(String text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffer, DisplayMode mode, int background, int light) {
        SaoFont f = pick(matrix);
        return f != this ? f.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light) : super.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light);
    }
    @Override public int drawInBatch(String text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffer, DisplayMode mode, int background, int light, boolean bidirectional) {
        SaoFont f = pick(matrix);
        return f != this ? f.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light, bidirectional) : super.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light, bidirectional);
    }
    @Override public int drawInBatch(Component text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffer, DisplayMode mode, int background, int light) {
        SaoFont f = pick(matrix);
        return f != this ? f.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light) : super.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light);
    }
    @Override public int drawInBatch(FormattedCharSequence text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffer, DisplayMode mode, int background, int light) {
        SaoFont f = pick(matrix);
        return f != this ? f.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light) : super.drawInBatch(text, x, y, color, shadow, matrix, buffer, mode, background, light);
    }
}
