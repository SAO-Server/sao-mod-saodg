package cn.saodg.client.ui.type;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
    private final SdfFace sao;
    private final Function<Integer, FontSet> fallback;
    private final float size, metricFactor;
    private final Map<Integer, SaoFont> siblings = new LinkedHashMap<>(8, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, SaoFont> eldest) {
            if (size() <= SIBLINGS) { return false; }
            eldest.getValue().set.close(); return true;
        }
    };

    SaoFont(OutlineFace face, SdfFace sao, Function<Integer, FontSet> fallback, float size, float metricFactor) { this(new SaoFontSet(face, sao, fallback, size, metricFactor, 0), face, sao, fallback, size, metricFactor); }
    private SaoFont(SaoFontSet set, OutlineFace face, SdfFace sao, Function<Integer, FontSet> fallback, float size, float metricFactor) {
        super(ignored -> set, false);
        this.set = set; this.face = face; this.sao = sao; this.fallback = fallback; this.size = size; this.metricFactor = metricFactor;
    }

    /** Line starts that read wrong in Chinese: closing marks stay with the glyph before them, opening marks with the one after. */
    private static final String NO_START = "，。、；：！？）」』》〕］｝”’%", NO_END = "（「『《〔［｛“‘";
    private static boolean latin(int cp) { return cp < 0x2E80 && cp != ' '; }
    /** Whether a line may break before {@code at}. */
    private static boolean breakable(int[] cps, int at) {
        int before = cps[at - 1], after = cps[at];
        return NO_START.indexOf(after) < 0 && NO_END.indexOf(before) < 0 && !(latin(before) && latin(after));
    }
    /** Wraps by this font's own advances, breaking between Chinese glyphs and at spaces, with the line-start rule above. */
    @Override public List<FormattedCharSequence> split(FormattedText text, int width) {
        int[][] cps = {new int[64]}; Style[][] styles = {new Style[64]}; int[] n = {0};
        text.visit((style, part) -> {
            StringDecomposer.iterateFormatted(part, style, (index, s, cp) -> {
                if (n[0] == cps[0].length) { cps[0] = java.util.Arrays.copyOf(cps[0], n[0] * 2); styles[0] = java.util.Arrays.copyOf(styles[0], n[0] * 2); }
                cps[0][n[0]] = cp; styles[0][n[0]++] = s; return true;
            });
            return java.util.Optional.empty();
        }, Style.EMPTY);
        var lines = new ArrayList<FormattedCharSequence>(); int[] c = cps[0]; Style[] st = styles[0];
        int start = 0, count = n[0]; float used = 0;
        for (int i = 0; i < count; i++) {
            if (c[i] == '\n') { lines.add(line(c, st, start, i)); start = i + 1; used = 0; continue; }
            used += set.getGlyphInfo(c[i], false).getAdvance(st[i].isBold());
            if (used <= width || i == start) { continue; }
            int cut = i; while (cut > start + 1 && !breakable(c, cut)) { cut--; }
            if (cut <= start + 1 && !breakable(c, Math.max(start + 1, cut))) { cut = i; }
            lines.add(line(c, st, start, cut));
            start = cut; while (start < count && c[start] == ' ') { start++; }
            used = 0; for (int k = start; k <= i; k++) { used += set.getGlyphInfo(c[k], false).getAdvance(st[k].isBold()); }
            i = Math.max(i, start - 1);
        }
        if (start < count || lines.isEmpty()) { lines.add(line(c, st, start, count)); }
        return lines;
    }
    private static FormattedCharSequence line(int[] c, Style[] st, int from, int to) {
        while (to > from && c[to - 1] == ' ') { to--; }
        var runs = new ArrayList<FormattedCharSequence>(); var run = new StringBuilder(); Style style = null;
        for (int i = from; i < to; i++) {
            if (style != null && !style.equals(st[i])) { runs.add(FormattedCharSequence.forward(run.toString(), style)); run.setLength(0); }
            style = st[i]; run.appendCodePoint(c[i]);
        }
        if (style != null) { runs.add(FormattedCharSequence.forward(run.toString(), style)); }
        return runs.size() == 1 ? runs.get(0) : FormattedCharSequence.composite(runs);
    }

    void closeAll() { set.close(); for (SaoFont sibling : siblings.values()) { sibling.set.close(); } siblings.clear(); }

    private SaoFont pick(Matrix4f m) {
        float own = set.rasterScale(), device = (float) Math.sqrt(Math.abs(m.m00() * m.m11() - m.m01() * m.m10())) * (float) Minecraft.getInstance().getWindow().getGuiScale();
        if (!(device > .25F) || device > 16 || Math.abs(device / own - 1) < .02F) { return this; }
        int key = Math.round(device * 16);
        SaoFont sibling = siblings.get(key);
        if (sibling == null) {
            sibling = new SaoFont(new SaoFontSet(face, sao, fallback, size, metricFactor, key / 16F), face, sao, fallback, size, metricFactor);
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
