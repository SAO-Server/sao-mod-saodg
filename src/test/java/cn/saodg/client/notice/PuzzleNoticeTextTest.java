package cn.saodg.client.notice;

import cn.saodg.client.HudDock;
import cn.saodg.client.notice.PuzzleNoticeText.Kind;
import cn.saodg.client.notice.PuzzleNoticeText.Tone;
import cn.saodg.client.ui.DungeonHudPainter;
import cn.saodg.client.ui.PuzzleCardPainter;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The puzzle instructions that used to flood chat, as the column card sees them (their zh_cn text, filled in). */
class PuzzleNoticeTextTest {
    private static final JsonObject LANG;
    static {
        try { LANG = JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/saodg/lang/zh_cn.json"))).getAsJsonObject(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    static String t(String key, Object... args) {
        String v = LANG.get(key).getAsString();
        for (Object a : args) { v = v.replaceFirst("%s", java.util.regex.Matcher.quoteReplacement(String.valueOf(a))); }
        return v;
    }
    /** Every covered key with the arguments the server sends. */
    static final Map<String, Object[]> SENT = Map.ofEntries(
            Map.entry("saodg.puzzle.circuit", new Object[] {"U2 → STAR | V2 → STAR | W2 → 断开"}),
            Map.entry("saodg.puzzle.circuit_delta", new Object[] {"U2 → V1 | V2 → 断开 | W2 → STAR"}),
            Map.entry("saodg.puzzle.motor_ready", new Object[0]), Map.entry("saodg.puzzle.motor_running", new Object[0]),
            Map.entry("saodg.puzzle.motor_bonus_done", new Object[0]), Map.entry("saodg.puzzle.motor_failed", new Object[0]),
            Map.entry("saodg.puzzle.circuit_bonus", new Object[] {40}), Map.entry("saodg.puzzle.motor_short_circuit", new Object[] {9}),
            Map.entry("saodg.puzzle.short_circuit", new Object[] {9}), Map.entry("saodg.puzzle.light", new Object[] {"/", "\\", "/"}),
            Map.entry("saodg.puzzle.runes", new Object[] {2, 1, 3, 1}), Map.entry("saodg.puzzle.seals", new Object[] {3, 1, 2, 0}),
            Map.entry("saodg.puzzle.balance", new Object[] {"[1, 0, 2]", "[12]", "[13]"}),
            Map.entry("saodg.puzzle.flow", new Object[] {"[0, 2, 1]", "[3, 1, 2]", "[3, 2, 1]"}),
            Map.entry("saodg.puzzle.enter", new Object[0]), Map.entry("saodg.puzzle.reset_crouch", new Object[0]),
            Map.entry("saodg.puzzle.state", new Object[] {2, 0}), Map.entry("saodg.puzzle.completed", new Object[0]),
            Map.entry("saodg.puzzle.short_failed", new Object[0]), Map.entry("saodg.ui.exit_step", new Object[] {"东", 4}));

    private static String joined(List<PuzzleNoticeText.Block> blocks) {
        var out = new StringBuilder(); for (var b : blocks) { for (var t : b.tokens()) { out.append(t.text()); } } return out.toString();
    }
    private static String words(String text) { return text.replaceAll("[\\s。；：，、|→]", ""); }

    @Test void everyWordIsKeptInOrder() {
        assertEquals(PuzzleNoticeText.HEADINGS.keySet(), SENT.keySet(), "every covered key is exercised");
        for (var entry : SENT.entrySet()) {
            String text = t(entry.getKey(), entry.getValue()), heading = LANG.get(PuzzleNoticeText.heading(entry.getKey())).getAsString();
            var blocks = PuzzleNoticeText.parse(text, heading);
            String kept = words(joined(blocks)), sent = words(text);
            // A lead naming the card's own heading is shown once, as the heading.
            if (!sent.equals(kept)) { assertEquals(sent, words(heading) + kept, entry.getKey()); }
            assertTrue(PuzzleNoticeText.covered(entry.getKey(), entry.getValue().length), entry.getKey());
        }
    }

    @Test void circuitStepsBecomeChipsWithArrowsAndTheShortIsRed() {
        String text = t("saodg.puzzle.circuit", "U2 → STAR | V2 → STAR | W2 → 断开");
        var blocks = PuzzleNoticeText.parse(text, "星三角接线");
        var routes = blocks.get(0).tokens();
        assertEquals(List.of("当前", "U2 → STAR", "V2 → STAR", "W2 → 断开"), routes.stream().map(PuzzleNoticeText.Token::text).toList());
        assertEquals(Kind.LABEL, routes.get(0).kind());
        var steps = blocks.stream().filter(b -> b.tokens().stream().anyMatch(t -> t.kind() == Kind.ARROW)).findFirst().orElseThrow().tokens();
        assertEquals(List.of("右键依次切换：", "原 Δ", "→", "断开", "→", "星点", "→", "自身绕组首端（短路）"), steps.stream().map(PuzzleNoticeText.Token::text).toList());
        assertEquals(Tone.WARN, steps.get(steps.size() - 1).tone(), "the short is a red chip");
        assertEquals(Kind.CHIP, steps.get(3).kind());
        assertTrue(blocks.stream().anyMatch(b -> b.tone() == Tone.REWARD && b.plain().contains("额外奖励")), "reward strip");
        assertTrue(blocks.stream().anyMatch(b -> b.tone() == Tone.WARN && b.plain().equals("短路会爆炸并雷击触发者")), "warning strip");
        assertTrue(blocks.stream().anyMatch(b -> b.tone() == Tone.DONE && b.plain().equals("接成 Y 形即完成房间")), "goal strip");
    }

    @Test void readingsAndValuesBecomeChips() {
        var light = PuzzleNoticeText.parse(t("saodg.puzzle.light", "/", "\\", "/"), "光路重构").get(0).tokens();
        assertEquals(List.of("当前镜面：", "1=/", "2=\\", "3=/"), light.stream().map(PuzzleNoticeText.Token::text).toList());
        var runes = PuzzleNoticeText.parse(t("saodg.puzzle.runes", 2, 1, 3, 1), "符文顺序").get(0).tokens();
        assertTrue(runes.stream().filter(x -> x.kind() == Kind.CHIP).map(PuzzleNoticeText.Token::text).toList().containsAll(List.of("红=1", "绿=2", "蓝=3", "2", "1", "3")));
        var balance = PuzzleNoticeText.parse(t("saodg.puzzle.balance", "[1, 0, 2]", "[12]", "[13]"), "砝码配平");
        assertTrue(balance.stream().flatMap(b -> b.tokens().stream()).anyMatch(x -> x.kind() == Kind.CHIP && x.text().equals("[1, 0, 2]")));
    }

    @Test void motorReadyReadsAsDoneThenReward() {
        var blocks = PuzzleNoticeText.parse(t("saodg.puzzle.motor_ready"), "星三角接线");
        assertEquals(List.of(Tone.DONE, Tone.TEXT, Tone.REWARD), blocks.stream().map(PuzzleNoticeText.Block::tone).toList());
        assertEquals("Y 形接线完成，房间已清除！", blocks.get(0).plain());
    }

    @Test void onlyOurShapeIsTaken() {
        assertFalse(PuzzleNoticeText.covered("saodg.puzzle.circuit", 0), "wrong argument count stays in chat");
        assertFalse(PuzzleNoticeText.covered("saodg.puzzle.type.circuit", 0));
        assertFalse(PuzzleNoticeText.covered("chat.type.text", 2));
        assertFalse(PuzzleNoticeText.covered("saodg.room.completed", 1), "the progress cards keep their own path");
    }

    @Test void chatKeepsOneShortLine() {
        var blocks = PuzzleNoticeText.parse(t("saodg.puzzle.circuit", "U2 → STAR | V2 → STAR | W2 → 断开"), "星三角接线");
        String line = PuzzleNoticeText.shortForm("星三角接线", blocks);
        assertEquals("星三角接线 · 当前 U2 → STAR、V2 → STAR、W2 → 断开", line);
        assertFalse(line.contains("\n"));
        assertTrue(PuzzleNoticeText.duration(t("saodg.puzzle.circuit", "x")) >= 10000, "long enough to read 135 characters");
        assertTrue(PuzzleNoticeText.duration("短") >= 3400);
        assertTrue(PuzzleNoticeText.duration("长".repeat(400)) <= 15000);
    }

    private static int width(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }

    @Test void cardLaysOutInsideTheColumnAndPages() {
        for (int cardWidth : new int[] {DungeonHudPainter.CARD_W, DungeonHudPainter.size(true, 2, true)[0]}) {
            for (var entry : SENT.entrySet()) {
                String heading = LANG.get(PuzzleNoticeText.heading(entry.getKey())).getAsString();
                var blocks = PuzzleNoticeText.parse(t(entry.getKey(), entry.getValue()), heading);
                var layout = PuzzleCardPainter.layout(blocks, cardWidth, PuzzleNoticeTextTest::width);
                for (var row : layout.rows()) {
                    for (var piece : row.pieces()) {
                        assertTrue(piece.x() >= PuzzleCardPainter.LEFT - 1e-3 && piece.x() + piece.w() <= cardWidth - PuzzleCardPainter.RIGHT + 1e-3,
                                entry.getKey() + " @" + cardWidth + " piece out of the card: " + piece);
                    }
                }
                for (int page = 0; page < layout.pages(); page++) {
                    var rows = layout.page(page);
                    assertTrue(rows.size() <= PuzzleCardPainter.PAGE_ROWS);
                    assertTrue(rows.get(rows.size() - 1).y() + PuzzleCardPainter.ROW <= layout.pageHeight() + 1e-3, entry.getKey() + " page " + page + " fits");
                }
                int pageHeight = layout.pageHeight();
                // The card with the HUD in the docked column at 1080p and 720p GUI 3 (and 720p GUI 4): no overlap.
                for (int[] screen : new int[][] {{640, 360, 3}, {427, 240, 3}, {320, 180, 4}}) {
                    var place = HudDock.place(screen[0], screen[1], screen[2], DungeonHudPainter.size(true, 2, false), DungeonHudPainter.size(true, 2, true), .85, HudDock.DEFAULT_X, HudDock.DEFAULT_Y);
                    int[] size = DungeonHudPainter.size(true, 2, place.horizontal());
                    var stack = HudDock.stack(screen[0], screen[1], screen[2], place, size, DungeonHudPainter.noticeHeightFor(pageHeight), .85, true);
                    double hudBottom = stack.hud().y() + size[1] * stack.hud().scale(), cardBottom = stack.card().y() + DungeonHudPainter.noticeHeightFor(pageHeight) * stack.card().scale();
                    assertTrue(stack.card().y() - DungeonHudPainter.NOTICE_DROP * stack.card().scale() >= hudBottom - 1e-6 || cardBottom <= stack.hud().y() + 1e-6, entry.getKey() + " overlaps the HUD");
                    assertTrue(cardBottom <= screen[1], entry.getKey() + " card on screen at " + screen[0] + "x" + screen[1]);
                }
            }
        }
    }
}
