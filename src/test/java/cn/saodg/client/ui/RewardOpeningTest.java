package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The chest opening stays inside its window, ends on time, lands every item in its well, and collapses to a fade under reduced motion. */
class RewardOpeningTest {
    private static final int LEFT = 160, TOP = 28, W = 320, PH = 304;

    private static RewardOpening.Spec spec(int items, boolean reduced) {
        var wells = new ArrayList<float[]>();
        int rows = (items + 6) / 7, areaTop = TOP + 140;
        for (int i = 0; i < items; i++) {
            int row = i / 7, cols = Math.min(7, items - row * 7);
            wells.add(new float[] {LEFT + (W - cols * 26) / 2F + i % 7 * 26 + 5, areaTop + (78 - rows * 26) / 2F + row * 26 + 5});
        }
        var others = List.of(new RewardOpening.Card("common", "普通档", LEFT + 56, TOP + 68, 64, 56), new RewardOpening.Card("fine", "精良档", LEFT + 128, TOP + 68, 64, 56));
        return RewardOpening.compose(new RewardOpening.Card("treasured", "珍藏档", LEFT + 200, TOP + 68, 64, 56), others, LEFT, TOP, W, PH - 10, wells,
                List.of("开启费用：150 珂尔", "地牢经验：240"), List.of(RewardChestPaint.Chip.COST, RewardChestPaint.Chip.XP), reduced);
    }

    @Test void runsAboutTwoSecondsAndStaysInsideTheWindow() {
        for (int items : new int[] {1, 6, 9, 21}) {
            var spec = spec(items, false); long end = RewardOpening.end(spec);
            assertTrue(end >= 1500 && end <= 2600, items + " items end at " + end);
            assertTrue(spec.finalHeight() < PH - 40, items + " items: the result window closes in (" + spec.finalHeight() + ")");
            for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) for (long t = 0; t <= end + 400; t += 10) {
                var rec = new Recorder(); var sprites = RewardOpening.paint(rec, pal, spec, t, 5000 + t); int wh = RewardOpening.windowHeight(spec, t);
                for (var m : rec.marks) {
                    assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + wh + .5F, items + " items t=" + t + " h=" + wh + " mark " + java.util.Arrays.toString(m));
                }
                for (var s : sprites) { assertTrue(s.cx() > LEFT && s.cx() < LEFT + W && s.cy() > TOP + 30 && s.cy() < TOP + wh - 8, "sprite at " + t); }
            }
            assertEquals(Math.round(spec.finalHeight()), RewardOpening.windowHeight(spec, end));
            var last = RewardOpening.paint(new Recorder(), SaoPalette.LIGHT, spec, end, 0);
            assertEquals(items, last.stream().filter(s -> s.item() >= 0 && s.count() && s.scale() == 1F).count(), "every item settled with its count");
        }
    }

    @Test void reducedMotionIsAShortFade() {
        var spec = spec(9, true);
        assertEquals(RewardOpening.FADE, RewardOpening.end(spec));
        var rec = new Recorder(); RewardOpening.paint(rec, SaoPalette.LIGHT, spec, 0, 0);
        assertTrue(RewardOpening.paint(new Recorder(), SaoPalette.LIGHT, spec, RewardOpening.FADE, 0).stream().filter(s -> s.item() >= 0).count() == 9);
        assertEquals(Math.round(spec.finalHeight()), RewardOpening.windowHeight(spec, 0));
    }

    private static RewardOpening.Spec rareSpec(int items, int rareAt) {
        var plain = spec(items, false); var rare = new ArrayList<Boolean>(); for (int i = 0; i < items; i++) { rare.add(i == rareAt); }
        return RewardOpening.compose(plain.card(), plain.others(), LEFT, TOP, W, PH - 10, plain.fromWells(), plain.chips(), plain.kinds(), false, rare);
    }

    @Test void rareFindsLandLastAfterAHeldBeat() {
        var spec = rareSpec(6, 1);
        long lastNormal = 0; for (int i = 0; i < 6; i++) { if (i != 1) { lastNormal = Math.max(lastNormal, RewardOpening.launch(spec, i) + RewardOpening.FLY); } }
        long rare = RewardOpening.launch(spec, 1);
        assertTrue(rare >= lastNormal + RewardOpening.HOLD, "rare launches after the last normal item lands and the held beat: " + rare + " vs " + lastNormal);
        assertEquals(RewardOpening.FLY * 3 / 2, RewardOpening.flight(spec, 1));
        assertEquals(java.util.List.of(rare + RewardOpening.RFLY), RewardOpening.rareLandings(spec));
        for (var sp : new RewardOpening.Spec[] {spec, rareSpec(21, 20), rareSpec(1, 0)}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) for (long t = 0; t <= RewardOpening.end(sp); t += 10) {
            var rec = new Recorder(); RewardOpening.paint(rec, pal, sp, t, t); int wh = RewardOpening.windowHeight(sp, t);
            for (var m : rec.marks) { assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + wh + .5F, "rare t=" + t + " mark " + java.util.Arrays.toString(m)); }
        }
        var last = RewardOpening.paint(new Recorder(), SaoPalette.DARK, spec, RewardOpening.end(spec), 0);
        assertEquals(6, last.stream().filter(s -> s.item() >= 0 && s.count() && s.scale() == 1F).count(), "every item settled, the rare one too");
    }

    @Test void rareRevealOnlyAddsItsOwnPart() {
        RewardOpening.Spec plain = spec(6, false), rare = rareSpec(6, 1), five = spec(5, false);
        long extra = RewardOpening.end(rare) - RewardOpening.end(plain);
        assertTrue(extra >= RewardOpening.HOLD + RewardOpening.RFLY && extra <= 900, "rare part adds " + extra + " ms");
        // the five normal items keep a normal run of five
        assertEquals(RewardOpening.launch(five, 4), RewardOpening.launch(rare, 5));
        // without a rare item nothing changes
        var none = RewardOpening.compose(plain.card(), plain.others(), LEFT, TOP, W, PH - 10, plain.fromWells(), plain.chips(), plain.kinds(), false, java.util.Collections.nCopies(6, false));
        assertEquals(RewardOpening.end(plain), RewardOpening.end(none));
        assertEquals(RewardOpening.summaryAt(6) + RewardOpening.SUM, RewardOpening.end(none));
        assertTrue(RewardOpening.rareLandings(none).isEmpty());
    }

    @Test void wellsLightInTurn() {
        assertEquals(0, RewardChestPaint.wellLight(0, 0));
        assertTrue(RewardChestPaint.wellLight(0, 300) > RewardChestPaint.wellLight(3, 300));
        assertEquals(1, RewardChestPaint.wellLight(20, 2000));
    }

    private static final class Recorder implements SaoSurface {
        final List<float[]> marks = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { if ((argb >>> 24) > 2 && x1 > x0 && y1 > y0) { marks.add(new float[] {x0, y0, x1, y1}); } }
        @Override public void poly(int argb, float... xy) {
            if ((argb >>> 24) <= 2) { return; }
            float a = 1e9F, b = 1e9F, c = -1e9F, d = -1e9F;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            marks.add(new float[] {a, b, c, d});
        }
        @Override public void text(String text, float x, float y, int argb) { if (!text.isEmpty()) { marks.add(new float[] {x, y, x + textWidth(text), y + 8}); } }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    }
}
