package cn.saodg.client.ui;

import cn.saodg.domain.puzzle.DeltaStarWiring;
import cn.saodg.domain.puzzle.PuzzleProgress;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The room tab's boards: names clear of every wire and beam, boards spread over their plates. */
class PuzzleBoardTest {
    private static int width(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    private static final PuzzleBoardPainter.WiringLabels LABELS = new PuzzleBoardPainter.WiringLabels("星点", "Y 形", "电动机", "Δ 形");
    /** Board widths at 1080p and 720p GUI 3 (panel width 600 and 411). */
    private static final int[] WIDTHS = {280, 185};

    /** Shortest distance from a segment to a box (0 when it crosses it). */
    static double distance(float ax, float ay, float bx, float by, float[] box) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i <= 400; i++) {
            double t = i / 400.0, x = ax + (bx - ax) * t, y = ay + (by - ay) * t;
            double dx = Math.max(Math.max(box[0] - x, 0), x - box[2]), dy = Math.max(Math.max(box[1] - y, 0), y - box[3]);
            best = Math.min(best, Math.hypot(dx, dy));
        }
        return best;
    }

    @Test void terminalNamesStayClearOfEveryWire() {
        for (int w : WIDTHS) {
            int[][] points = PuzzleBoardPainter.wiringPoints(300, 78, w);
            for (int route = 0; route < 64; route++) {
                int[] controls = {route & 3, route >> 2 & 3, route >> 4 & 3};
                for (var bridge : DeltaStarWiring.bridges(Arrays.stream(controls).boxed().toList())) {
                    var a = points[bridge.from().ordinal()]; var b = points[bridge.to().ordinal()];
                    for (var terminal : DeltaStarWiring.Terminal.values()) {
                        String name = terminal == DeltaStarWiring.Terminal.STAR ? LABELS.star() : terminal.name();
                        float[] box = PuzzleBoardPainter.wiringLabel(terminal, points, width(name));
                        // Half the wire's glow (2.4) plus a pixel of air.
                        assertTrue(distance(a[0] + .5F, a[1] + .5F, b[0] + .5F, b[1] + .5F, box) > 2.2,
                                "width " + w + " " + Arrays.toString(controls) + ": wire " + bridge + " touches " + name);
                    }
                }
            }
        }
    }

    @Test void wiringBoardUsesItsWholePlate() {
        for (int w : WIDTHS) {
            int[][] points = PuzzleBoardPainter.wiringPoints(300, 78, w);
            int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
            for (int[] point : points) { min = Math.min(min, point[0]); max = Math.max(max, point[0]); }
            assertTrue(max - min >= .6 * w, "terminals spread over " + (max - min) + " of " + w);
            assertEquals(300 + w / 2.0, points[DeltaStarWiring.Terminal.STAR.ordinal()][0], 1, "star point centred");
            for (int stage = 0; stage < 4; stage++) {
                for (int state = 0; state < 3; state++) {
                    var r = new Recorder(); PuzzleBoardPainter.wiring(r, SaoPalette.DARK, 300, 78, w, new int[] {2, 2, 0}, state, stage, LABELS, 1000);
                    for (float[] m : r.marks) { assertTrue(m[0] >= 299 && m[2] <= 300 + w + 1 && m[1] >= 78 && m[3] <= 78 + PuzzleBoardPainter.WIRING_H + 1.2F, "wiring paints off its plate: " + Arrays.toString(m)); }
                    // Names never overlap each other.
                    var names = new ArrayList<float[]>();
                    for (var t : DeltaStarWiring.Terminal.values()) { names.add(PuzzleBoardPainter.wiringLabel(t, PuzzleBoardPainter.wiringPoints(300, 78, w), width(t == DeltaStarWiring.Terminal.STAR ? "星点" : t.name()))); }
                    for (int i = 0; i < names.size(); i++) { for (int j = i + 1; j < names.size(); j++) {
                        float[] a = names.get(i), b = names.get(j); assertFalse(a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3], "names overlap");
                    } }
                }
            }
        }
    }

    @Test void stageStripReadsYMotorDelta() {
        var r = new Recorder(); PuzzleBoardPainter.stages(r, SaoPalette.DARK, 0, 0, new String[] {"Y 形", "电动机", "Δ 形"}, 2, false);
        assertEquals(List.of("Y 形", "电动机", "Δ 形"), r.texts);
        var fills = r.fillColours;
        assertTrue(fills.contains(PuzzleBoardPainter.solved(SaoPalette.DARK)), "done stage green");
        assertTrue(fills.contains(SaoPalette.DARK.amber()), "current stage amber");
        var failed = new Recorder(); PuzzleBoardPainter.stages(failed, SaoPalette.DARK, 0, 0, new String[] {"Y 形", "电动机", "Δ 形"}, 0, true);
        assertTrue(failed.fillColours.contains(PuzzleBoardPainter.failed(SaoPalette.DARK)), "shorted stage red");
    }

    @Test void mirrorNumbersStayClearOfTheBeam() {
        for (int cell : new int[] {12, 20}) {
            for (int m = 0; m < 8; m++) {
                int[] mirrors = {m & 1, m >> 1 & 1, m >> 2 & 1};
                var trace = PuzzleProgress.beamTrace(mirrors);
                int[][] nodes = {{0, 2}, {0, 0}, {2, 0}};
                float r = Math.max(3.5F, Math.min(7.5F, cell * .42F)), glow = Math.max(2.4F, cell * .22F) / 2;
                for (int i = 0; i < 3; i++) {
                    float cx = (nodes[i][0] + 2.5F) * cell, cy = (nodes[i][1] + 2.5F) * cell;
                    float[] box = PuzzleBoardPainter.mirrorLabel(cx, cy, r, 6);
                    for (int k = 1; k < trace.points().size(); k++) {
                        var a = trace.points().get(k - 1); var b = trace.points().get(k);
                        assertTrue(distance((a.x() + 2.5F) * cell, (a.z() + 2.5F) * cell, (b.x() + 2.5F) * cell, (b.z() + 2.5F) * cell, box) > glow,
                                "cell " + cell + " mirrors " + Arrays.toString(mirrors) + ": beam touches mirror " + (i + 1));
                    }
                }
            }
        }
    }

    @Test void sealsAndReadoutsFillTheirPlates() {
        for (int w : WIDTHS) {
            var r = new Recorder(); PuzzleBoardPainter.sealsBoard(r, SaoPalette.LIGHT, 300, 78, w, new boolean[] {true, false, true}, 1000);
            float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
            for (float[] m : r.marks) { assertTrue(m[0] >= 296 && m[2] <= 300 + w + 1.5F && m[3] <= 78 + PuzzleBoardPainter.SEALS_H + 1.5F, "seal off its plate"); if (m[3] - m[1] > 30 && m[3] - m[1] < 40) { min = Math.min(min, m[0]); max = Math.max(max, m[2]); } }
            assertTrue(max - min >= .55 * w, "seals spread over " + (max - min) + " of " + w);
            var c = new Recorder(); PuzzleBoardPainter.readout(c, SaoPalette.DARK, 300, 78, w, "2 / 3 / 5 砝码数量：", "", new int[] {1, 0, 2}, "当前值", "目标值", new int[] {4, 6, 2}, new int[] {4, 5, 3}, 1000);
            for (float[] m : c.marks) { assertTrue(m[0] >= 299 && m[2] <= 300 + w + 1 && m[3] <= 78 + PuzzleBoardPainter.READOUT_H + 1.2F, "readout off its plate: " + Arrays.toString(m)); }
        }
    }

    private static final class Recorder implements SaoSurface {
        final List<float[]> marks = new ArrayList<>(); final List<String> texts = new ArrayList<>(); final List<Integer> fillColours = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { fillColours.add(argb); if ((argb >>> 24) != 0 && x1 > x0 && y1 > y0) { marks.add(new float[] {x0, y0, x1, y1}); } }
        @Override public void poly(int argb, float... xy) {
            float a = Float.MAX_VALUE, b = Float.MAX_VALUE, c = -Float.MAX_VALUE, d = -Float.MAX_VALUE;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            if ((argb >>> 24) != 0) { marks.add(new float[] {a, b, c, d}); }
        }
        @Override public void text(String text, float x, float y, int argb) { texts.add(text); if (!text.isEmpty()) { marks.add(new float[] {x, y, x + textWidth(text), y + 8}); } }
        @Override public void text(String text, float x, float y, int argb, float scale) { texts.add(text); }
        @Override public int textWidth(String text) { return width(text); }
    }
}
