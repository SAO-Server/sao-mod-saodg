package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The room tab's left column: counts as chips, each line once, the hint strip on the board's grid. */
class RoomColumnTest {
    private static final String OBJECTIVE = "清房已完成 · 可选改接 Δ 获取额外奖励";

    @Test void countsSplitIntoLabelCountAndTheirRest() {
        assertEquals(new RoomColumnPainter.Stat("本房秘密：", "0/1", "", RoomColumnPainter.Tone.SECRET),
                RoomColumnPainter.stat("本房秘密：\u00010\u0002 / \u00011\u0002", RoomColumnPainter.Tone.SECRET));
        assertEquals(new RoomColumnPainter.Stat("本题失误记录：", "0/1", "（重置不清除）", RoomColumnPainter.Tone.WARN),
                RoomColumnPainter.stat("本题失误记录：\u00010\u0002 / 1（重置不清除）", RoomColumnPainter.Tone.WARN));
        assertEquals(new RoomColumnPainter.Stat("已接入星点：", "2/3", " 个绕组末端", RoomColumnPainter.Tone.PLAIN),
                RoomColumnPainter.stat("已接入星点：\u00012\u0002 / 3 个绕组末端", RoomColumnPainter.Tone.PLAIN));
        assertEquals("观察当前光线，调整三面镜子", RoomColumnPainter.stat("观察当前光线，调整三面镜子", RoomColumnPainter.Tone.PLAIN).label());
    }

    private static List<RoomColumnPainter.Stat> circuitDone() {
        return List.of(new RoomColumnPainter.Stat("本房秘密：", "0/1", "", RoomColumnPainter.Tone.SECRET),
                new RoomColumnPainter.Stat(OBJECTIVE, "", "", RoomColumnPainter.Tone.GOOD),
                new RoomColumnPainter.Stat("本题失误记录：", "0/1", "（重置不清除）", RoomColumnPainter.Tone.WARN));
    }

    @Test void theClearedCircuitLineIsShownOnce() {
        var r = new Recorder();
        RoomColumnPainter.column(r, SaoPalette.DARK, 12, 78, 276, OBJECTIVE, circuitDone(), "靠近蓝色线索石读取提示；红色陶瓦需潜行右键重置。", 220);
        String all = String.join("", r.texts);
        assertEquals(all.indexOf("可选改接"), all.lastIndexOf("可选改接"), "objective drawn once: " + r.texts);
        assertEquals(2, RoomColumnPainter.withoutRepeats(OBJECTIVE, circuitDone()).size());
    }

    @Test void countsSitInOneCompactRowWithLargeNumbers() {
        var stats = List.of(new RoomColumnPainter.Stat("本房秘密：", "0/1", "", RoomColumnPainter.Tone.SECRET),
                new RoomColumnPainter.Stat("本题失误记录：", "0/1", "（重置不清除）", RoomColumnPainter.Tone.WARN));
        var r = new Recorder(); float h = RoomColumnPainter.stats(r, SaoPalette.DARK, stats, 12, 100, 276);
        assertEquals(RoomColumnPainter.STAT_H, h, 1e-6, "both chips on one row at 1080p");
        assertTrue(r.scaled.stream().allMatch(sc -> sc >= 1.3F) && r.scaled.size() == 2, "counts drawn large");
        float narrow = RoomColumnPainter.stats(new Recorder(), SaoPalette.DARK, stats, 12, 100, 120);
        assertTrue(narrow > RoomColumnPainter.STAT_H, "wraps to a second row when narrow");
    }

    @Test void hintStripEndsOnTheBoardsBottom() {
        var r = new Recorder();
        float bottom = RoomColumnPainter.column(r, SaoPalette.LIGHT, 12, 78, 276, "当前目标：完成星三角接线", circuitDone(), "靠近蓝色线索石读取提示；红色陶瓦需潜行右键重置。装置在房间中右键操作，面板显示当前状态。", 78 + PuzzleBoardPainter.WIRING_H);
        assertEquals(78 + PuzzleBoardPainter.WIRING_H, bottom, .01, "hint strip aligned with the board");
        for (float[] m : r.marks) { assertTrue(m[0] >= 12 - 1e-3 && m[2] <= 12 + 276 + 1e-3, "column paints outside its width: " + java.util.Arrays.toString(m)); }
    }

    private static final class Recorder implements SaoSurface {
        final List<float[]> marks = new ArrayList<>(); final List<String> texts = new ArrayList<>(); final List<Float> scaled = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { if ((argb >>> 24) != 0 && x1 > x0 && y1 > y0) { marks.add(new float[] {x0, y0, x1, y1}); } }
        @Override public void poly(int argb, float... xy) {
            float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            if ((argb >>> 24) != 0) { marks.add(new float[] {a, b, c, d}); }
        }
        @Override public void text(String text, float x, float y, int argb) { texts.add(text); if (!text.isEmpty()) { marks.add(new float[] {x, y, x + textWidth(text), y + 8}); } }
        @Override public void text(String text, float x, float y, int argb, float scale) { texts.add(text); scaled.add(scale); marks.add(new float[] {x, y, x + textWidth(text) * scale, y + 8 * scale}); }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    }
}
