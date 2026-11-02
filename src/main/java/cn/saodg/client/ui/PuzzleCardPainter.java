package cn.saodg.client.ui;

import cn.saodg.client.notice.PuzzleNoticeText.Block;
import cn.saodg.client.notice.PuzzleNoticeText.Kind;
import cn.saodg.client.notice.PuzzleNoticeText.Tone;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * The body of a puzzle instruction card in the HUD column: each sentence a row group, steps and readings as HUD chips
 * joined by small amber arrows, warnings on a red strip, rewards on a gold strip, finished steps on a green strip,
 * plain sentences behind a small diamond. Laid out once per width (pure), then painted a page of rows at a time.
 */
public final class PuzzleCardPainter {
    private PuzzleCardPainter() {}

    public static final int ROW = 12, BLOCK_GAP = 2, PAGE_ROWS = 5, LEFT = 11, RIGHT = 5, ARROW_W = 9, CHIP_PAD = 4;
    public record Piece(Kind kind, String text, Tone tone, float x, float w) {}
    public record Row(Tone tone, boolean first, boolean last, float y, List<Piece> pieces) {}
    /** Rows, the first row of each page (a page ends before a sentence rather than inside it when it can), page height. */
    public record Layout(List<Row> rows, List<Integer> starts, int pageHeight) {
        public int pages() { return starts.size(); }
        /** Rows of page {@code page}, their y measured from the top of that page. */
        public List<Row> page(int page) {
            var out = new ArrayList<Row>(); if (page < 0 || page >= starts.size()) { return out; }
            int from = starts.get(page), to = page + 1 < starts.size() ? starts.get(page + 1) : rows.size();
            if (from >= to) { return out; }
            float base = rows.get(from).y() - (rows.get(from).first() && from > 0 ? BLOCK_GAP : 0);
            for (int i = from; i < to; i++) { var r = rows.get(i); out.add(new Row(r.tone(), r.first(), r.last(), r.y() - base, r.pieces())); }
            return out;
        }
    }
    private static final String NO_START = "，。、；：！？）」』》%";
    private static boolean word(char c) { return c < 128 && Character.isLetterOrDigit(c); }

    public static Layout layout(List<Block> blocks, int width, ToIntFunction<String> measure) {
        var rows = new ArrayList<Row>(); float y = 0, limit = width - RIGHT;
        for (int b = 0; b < blocks.size(); b++) {
            var block = blocks.get(b); if (b > 0) { y += BLOCK_GAP; }
            var pieces = new ArrayList<Piece>(); float x = LEFT; int start = rows.size();
            var tokens = block.tokens();
            for (int t = 0; t < tokens.size(); t++) {
                var token = tokens.get(t);
                switch (token.kind()) {
                    case CHIP -> {
                        // A little air between a label or prose and the chip after it.
                        if (!pieces.isEmpty() && pieces.get(pieces.size() - 1).kind() != Kind.CHIP && pieces.get(pieces.size() - 1).kind() != Kind.ARROW) { x += 3; }
                        float w = Math.min(limit - LEFT, measure.applyAsInt(token.text()) + 2 * CHIP_PAD + 1.5F);
                        if (x + w > limit && !pieces.isEmpty()) { rows.add(new Row(block.tone(), false, false, y, List.copyOf(pieces))); pieces.clear(); y += ROW; x = LEFT; }
                        pieces.add(new Piece(Kind.CHIP, token.text(), token.tone(), x, w)); x += w + 2;
                    }
                    case ARROW -> {
                        // An arrow goes with the chip after it.
                        float next = t + 1 < tokens.size() ? measure.applyAsInt(tokens.get(t + 1).text()) + 2 * CHIP_PAD + 1.5F : 0;
                        if (x + ARROW_W + next > limit && !pieces.isEmpty()) { rows.add(new Row(block.tone(), false, false, y, List.copyOf(pieces))); pieces.clear(); y += ROW; x = LEFT; }
                        pieces.add(new Piece(Kind.ARROW, token.text(), token.tone(), x, ARROW_W)); x += ARROW_W + 1;
                    }
                    default -> {
                        String text = token.text(); int i = 0;
                        while (i < text.length()) {
                            if (x == LEFT) { while (i < text.length() && text.charAt(i) == ' ') { i++; } if (i >= text.length()) { break; } }
                            int from = i; float w = 0;
                            while (i < text.length()) {
                                int cp = text.codePointAt(i);
                                float a = measure.applyAsInt(new String(Character.toChars(cp)));
                                if (x + w + a > limit && (i > from || x > LEFT)) { break; }
                                w += a; i += Character.charCount(cp);
                            }
                            if (i < text.length() && i > from) {
                                // No closing mark at a line start, and no Latin word or number cut in two.
                                int back = i;
                                if (NO_START.indexOf(text.charAt(i)) >= 0) { back = i - 1; }
                                else if (word(text.charAt(i)) && word(text.charAt(i - 1))) { while (back > from && word(text.charAt(back - 1))) { back--; } }
                                if (back > from || (back == from && x > LEFT)) { i = back; }
                            }
                            var run = new StringBuilder(text.substring(from, i)); w = measure.applyAsInt(run.toString());
                            if (run.length() > 0) { pieces.add(new Piece(token.kind(), run.toString(), token.tone(), x, w)); x += w; }
                            if (i < text.length()) { rows.add(new Row(block.tone(), false, false, y, List.copyOf(pieces))); pieces.clear(); y += ROW; x = LEFT; }
                        }
                    }
                }
            }
            if (!pieces.isEmpty()) { rows.add(new Row(block.tone(), false, false, y, List.copyOf(pieces))); y += ROW; }
            if (rows.size() > start) {
                rows.set(start, new Row(rows.get(start).tone(), true, rows.get(start).last(), rows.get(start).y(), rows.get(start).pieces()));
                int end = rows.size() - 1; rows.set(end, new Row(rows.get(end).tone(), rows.get(end).first(), true, rows.get(end).y(), rows.get(end).pieces()));
            }
        }
        var starts = new ArrayList<Integer>(); starts.add(0);
        for (int at = 0; at < rows.size(); ) {
            int end = Math.min(rows.size(), at + PAGE_ROWS);
            if (end < rows.size() && !rows.get(end).first()) {
                int back = end; while (back > at + 1 && !rows.get(back).first()) { back--; }
                if (back > at + 1 || rows.get(back).first() && back > at) { end = back; }
            }
            if (end < rows.size()) { starts.add(end); }
            at = end;
        }
        var built = new Layout(List.copyOf(rows), List.copyOf(starts), 0); int height = 0;
        for (int page = 0; page < built.pages(); page++) {
            var r = built.page(page); if (!r.isEmpty()) { height = Math.max(height, Math.round(r.get(r.size() - 1).y()) + ROW); }
        }
        return new Layout(built.rows(), built.starts(), Math.max(ROW, height));
    }

    public static int toneColor(SaoPalette p, Tone tone) {
        return switch (tone) { case WARN -> p.no(); case REWARD -> p.amber(); case DONE -> SaoPainter.HP_GREEN; default -> p.amber(); };
    }

    /** A small amber arrow pointing right, centred on (cx, cy). */
    public static void arrow(SaoSurface s, SaoPalette p, float cx, float cy, float opacity) {
        s.fill(cx - 3, cy - .4F, cx + 1, cy + .4F, SaoPalette.alpha(p.amber(), opacity));
        s.poly(SaoPalette.alpha(p.amber(), opacity), cx + 3, cy, cx, cy - 2.2F, cx, cy + 2.2F);
    }

    /** Paints one page of rows from {@code top}; {@code rise} eases a turned page's rows up into place. */
    public static void paint(SaoSurface s, SaoPalette p, List<Row> rows, float width, float top, float opacity, float rise) {
        paint(s, p, rows, 0, width, top, opacity, rise);
    }
    /** As above, with the card's left edge at {@code left}. */
    public static void paint(SaoSurface s, SaoPalette p, List<Row> rows, float left, float width, float top, float opacity, float rise) {
        if (left != 0) { var shifted = new ArrayList<Row>(); for (var r : rows) { var moved = new ArrayList<Piece>(); for (var c : r.pieces()) { moved.add(new Piece(c.kind(), c.text(), c.tone(), c.x() + left, c.w())); } shifted.add(new Row(r.tone(), r.first(), r.last(), r.y(), moved)); } rows = shifted; }
        for (var row : rows) {
            float y = top + row.y() + rise;
            if (row.tone() != Tone.TEXT) {
                int c = 0xFF000000 | toneColor(p, row.tone());
                s.fill(left + 4, y - (row.first() ? 0 : 1), left + width - 4, y + ROW - 1, SaoPalette.alpha(c, .16F * opacity));
                s.fill(left + 4, y - (row.first() ? 0 : 1), left + 5.5F, y + ROW - 1, SaoPalette.alpha(c, opacity));
            } else if (row.first()) {
                SaoPainter.diamond(s, left + 7, y + 5.5F, 1.9F, SaoPalette.alpha(p.rule(), opacity));
            }
            for (var piece : row.pieces()) {
                switch (piece.kind()) {
                    case CHIP -> {
                        int tick = 0xFF000000 | (piece.tone() == Tone.TEXT ? p.amber() : toneColor(p, piece.tone()));
                        int plate = piece.tone() == Tone.WARN ? SaoPalette.alpha(tick, .28F) : p.dark() ? 0x40FFFFFF : 0x8CFFFFFF;
                        s.fill(piece.x(), y, piece.x() + piece.w(), y + SaoPainter.CHIP_H, SaoPalette.alpha(plate, opacity));
                        s.fill(piece.x(), y, piece.x() + 1.5F, y + SaoPainter.CHIP_H, SaoPalette.alpha(tick, opacity));
                        String text = SaoPainter.fit(s, piece.text(), Math.max(1, Math.round(piece.w() - 2 * CHIP_PAD - 1.5F)));
                        s.text(text, piece.x() + 1.5F + CHIP_PAD, y + 2, SaoPalette.alpha(p.hudInk(), Math.max(.02F, opacity)));
                    }
                    case ARROW -> arrow(s, p, piece.x() + piece.w() / 2F, y + SaoPainter.CHIP_H / 2F, opacity);
                    case LABEL -> s.text(piece.text(), piece.x(), y + 2, SaoPalette.alpha(p.hudQuiet(), Math.max(.02F, opacity)));
                    default -> s.text(piece.text(), piece.x(), y + 2, SaoPalette.alpha(row.tone() == Tone.TEXT ? p.hudText(0xDCEAF0) : p.hudInk(), Math.max(.02F, opacity)));
                }
            }
        }
    }
}
