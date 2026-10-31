package cn.saodg.client.ui;

import cn.saodg.client.notice.PuzzleNoticeText;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The room tab's left column on one grid with the board: the objective, then the room's counts as SAO chips in a row
 * (their own words, the count drawn large), then the in-world hint as a strip of bullet rows whose bottom lines up
 * with the board's. Pure: the client draws it on GuiSurface, the preview on Java2D.
 */
public final class RoomColumnPainter {
    private RoomColumnPainter() {}

    public static final int LINE = 10, STAT_H = 18, STAT_GAP = 4, GAP = 6;
    public static final float COUNT_SCALE = 1.35F;
    public enum Tone { PLAIN, SECRET, WARN, GOOD }
    /** One count: their label, the count itself and what follows it ({@code 本题失误记录：} {@code 0 / 1} {@code （重置不清除）}). */
    public record Stat(String label, String count, String suffix, Tone tone) {
        public String text() { return label + count + suffix; }
    }

    private static final Pattern TRAILING_TOTAL = Pattern.compile("^(\\s*/\\s*\\d+)");
    /**
     * Splits a formatted line whose arguments were wrapped in \u0001 … \u0002 into label, count and the rest; a
     * literal " / N" right after the last argument belongs to the count. Without arguments it is all label.
     */
    public static Stat stat(String marked, Tone tone) {
        int a = marked.indexOf('\u0001'), b = marked.lastIndexOf('\u0002');
        if (a < 0 || b < a) { return new Stat(marked.replace("\u0001", "").replace("\u0002", ""), "", "", tone); }
        String label = marked.substring(0, a), count = marked.substring(a, b + 1).replace("\u0001", "").replace("\u0002", ""), rest = marked.substring(b + 1);
        var total = TRAILING_TOTAL.matcher(rest);
        if (total.find()) { count = count + total.group(1); rest = rest.substring(total.end()); }
        // The count reads as one number pair: 0/1, set large.
        return new Stat(label, count.strip().replaceAll("\\s*/\\s*", "/"), rest, tone);
    }

    /** A status that only repeats the objective is shown once, as the objective. */
    public static List<Stat> withoutRepeats(String objective, List<Stat> stats) {
        var out = new ArrayList<Stat>(); var seen = new java.util.HashSet<String>(); seen.add(norm(objective));
        for (var stat : stats) { if (seen.add(norm(stat.text()))) { out.add(stat); } }
        return out;
    }
    private static String norm(String text) { return text.replaceAll("\\s", ""); }

    public static int toneColor(SaoPalette p, Tone tone) {
        return switch (tone) { case SECRET -> p.amber(); case WARN -> 0xFFEFB978; case GOOD -> SaoPainter.HP_GREEN; default -> 0xFF8DD9F2; };
    }

    /** Wraps by character to {@code width}; no closing mark starts a line. */
    public static List<String> wrap(SaoSurface s, String text, float width) {
        var lines = new ArrayList<String>(); var line = new StringBuilder(); float w = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i); String ch = new String(Character.toChars(cp)); float a = s.textWidth(ch);
            if (w + a > width && line.length() > 0 && "，。、；：！？）".indexOf(cp) < 0) { lines.add(line.toString()); line.setLength(0); w = 0; }
            line.appendCodePoint(cp); w += a; i += Character.charCount(cp);
        }
        if (line.length() > 0) { lines.add(line.toString()); }
        return lines;
    }

    /** The chips' height when laid out in {@code width}. */
    public static float statsHeight(SaoSurface s, List<Stat> stats, float width) { return stats(s, null, stats, 0, 0, width); }

    /** Lays out (and, with a palette, paints) the stat chips from (x, y); returns the height used. */
    public static float stats(SaoSurface s, SaoPalette p, List<Stat> stats, float x, float y, float width) {
        float cx = x, cy = y, rowH = 0;
        for (var stat : stats) {
            if (stat.count().isEmpty()) {
                // A status sentence without a count: a full-width chip, wrapped.
                if (cx > x) { cy += rowH + STAT_GAP; cx = x; rowH = 0; }
                var lines = wrap(s, stat.label(), width - 10);
                float h = Math.max(STAT_H, lines.size() * LINE + 7);
                if (p != null) {
                    plate(s, p, cx, cy, width, h, stat.tone());
                    for (int i = 0; i < lines.size(); i++) { s.text(lines.get(i), cx + 6, cy + (h - lines.size() * LINE) / 2F + 1 + i * LINE, p.ink()); }
                }
                cy += h + STAT_GAP; rowH = 0; continue;
            }
            float labelW = s.textWidth(stat.label()), countW = s.textWidth(stat.count()) * COUNT_SCALE, suffixW = s.textWidth(stat.suffix());
            float w = Math.min(width, 6 + labelW + 2 + countW + (suffixW > 0 ? 2 + suffixW : 0) + 6);
            if (cx > x && cx + w > x + width) { cy += rowH + STAT_GAP; cx = x; rowH = 0; }
            if (p != null) {
                plate(s, p, cx, cy, w, STAT_H, stat.tone());
                float tx = cx + 6, base = cy + (STAT_H - 8) / 2F + 1;
                float room = w - 12;
                String label = SaoPainter.fit(s, stat.label(), Math.max(1, Math.round(room - countW)));
                s.text(label, tx, base, p.ink()); tx += s.textWidth(label) + 2;
                // The count in the tone's colour, held to text contrast on either theme.
                s.text(stat.count(), tx, cy + (STAT_H - 8 * COUNT_SCALE) / 2F + .5F, p.text(0xFF000000 | toneColor(p, stat.tone())), COUNT_SCALE); tx += countW + 2;
                if (suffixW > 0) { s.text(SaoPainter.fit(s, stat.suffix(), Math.max(1, Math.round(cx + w - 6 - tx))), tx, base, p.muted()); }
            }
            cx += w + STAT_GAP; rowH = Math.max(rowH, STAT_H);
        }
        return cy + rowH - y;
    }
    private static void plate(SaoSurface s, SaoPalette p, float x, float y, float w, float h, Tone tone) {
        s.fill(x, y, x + w, y + h, p.dark() ? 0x33FFFFFF : 0x8CFFFFFF);
        s.fill(x, y + h - .75F, x + w, y + h, SaoPalette.alpha(p.rule(), .5F));
        s.fill(x, y, x + 1.5F, y + h, 0xFF000000 | toneColor(p, tone));
    }

    /** The in-world hint as bullet rows on a quiet strip, laid out to {@code width}. */
    public static PuzzleCardPainter.Layout hint(SaoSurface s, String text, int width) {
        return PuzzleCardPainter.layout(PuzzleNoticeText.parse(text, ""), width, s::textWidth);
    }
    public static float hintHeight(PuzzleCardPainter.Layout layout) {
        return layout.rows().isEmpty() ? 0 : layout.rows().get(layout.rows().size() - 1).y() + PuzzleCardPainter.ROW + 4;
    }
    public static void paintHint(SaoSurface s, SaoPalette p, PuzzleCardPainter.Layout layout, float x, float y, float width) {
        float h = hintHeight(layout);
        s.fill(x, y, x + width, y + h, p.dark() ? 0x1AFFFFFF : 0x59FFFFFF);
        s.fill(x, y, x + width, y + .75F, SaoPalette.alpha(p.rule(), .6F));
        PuzzleCardPainter.paint(s, p, layout.rows(), x, width, y + 3, 1, 0);
    }

    /**
     * The whole column from the body grid line: objective lines, stat chips, and the hint strip, whose bottom meets
     * {@code alignBottom} (the board's bottom) unless the chips push it lower. Returns the column's bottom.
     */
    public static float column(SaoSurface s, SaoPalette p, float x, float y, float width, String objective, List<Stat> stats, String hint, float alignBottom) {
        var lines = wrap(s, objective, width); if (lines.size() > 2) { lines = new ArrayList<>(lines.subList(0, 2)); lines.set(1, SaoPainter.fit(s, lines.get(1) + "…", Math.round(width))); }
        for (int i = 0; i < lines.size(); i++) { s.text(lines.get(i), x, y + i * LINE, p.ink()); }
        float at = y + lines.size() * LINE + GAP;
        at += stats(s, p, withoutRepeats(objective, stats), x, at, width);
        if (hint == null || hint.isEmpty()) { return at; }
        var layout = hint(s, hint, Math.round(width));
        float top = Math.max(at + GAP + 2, alignBottom - hintHeight(layout));
        paintHint(s, p, layout, x, top, width);
        return top + hintHeight(layout);
    }
}
