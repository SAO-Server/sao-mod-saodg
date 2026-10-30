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
                List.of("开启费用：150 珂尔", "地牢经验：240"), List.of(RewardChestPaint.Chip.COST, RewardChestPaint.Chip.XP), reduced).quick(true);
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
        return RewardOpening.compose(plain.card(), plain.others(), LEFT, TOP, W, PH - 10, plain.fromWells(), plain.chips(), plain.kinds(), false, rare).quick(true);
    }

    @Test void rareFindsFlyInTheirTurnAndTakeAlittleLonger() {
        var spec = rareSpec(6, 1); var plain = spec(6, false);
        for (int i = 0; i < 6; i++) { assertEquals(RewardOpening.launch(plain, i), RewardOpening.launch(spec, i), "launch order unchanged"); }
        assertEquals(Math.round(RewardOpening.FLY * 1.3), RewardOpening.flight(spec, 1), 1);
        assertEquals(RewardOpening.FLY, RewardOpening.flight(spec, 0));
        assertEquals(java.util.List.of(RewardOpening.launch(spec, 1) + RewardOpening.RFLY), RewardOpening.rareLandings(spec));
        for (var sp : new RewardOpening.Spec[] {spec, rareSpec(21, 20), rareSpec(1, 0), rareSpec(9, 0).quick(false)}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) for (long t = 0; t <= RewardOpening.end(sp); t += 10) {
            var rec = new Recorder(); RewardOpening.paint(rec, pal, sp, t, t); int wh = RewardOpening.windowHeight(sp, t);
            for (var m : rec.marks) { assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + wh + .5F, "rare t=" + t + " mark " + java.util.Arrays.toString(m)); }
        }
        var last = RewardOpening.paint(new Recorder(), SaoPalette.DARK, spec, RewardOpening.end(spec), 0);
        assertEquals(6, last.stream().filter(s -> s.item() >= 0 && s.count() && s.scale() == 1F).count(), "every item settled, the rare one too");
    }

    @Test void rareRevealOnlyAddsItsOverrun() {
        RewardOpening.Spec plain = spec(6, false), early = rareSpec(6, 0), lastOne = rareSpec(6, 5);
        long overrun = RewardOpening.RFLY + RewardOpening.RPOP - RewardOpening.FLY - RewardOpening.POP;
        assertEquals(RewardOpening.end(plain) + overrun, RewardOpening.end(lastOne), "the last item rare: grows by its overrun");
        assertTrue(RewardOpening.end(early) - RewardOpening.end(plain) < overrun, "an early rare item overlaps the rest");
        var none = RewardOpening.compose(plain.card(), plain.others(), LEFT, TOP, W, PH - 10, plain.fromWells(), plain.chips(), plain.kinds(), false, java.util.Collections.nCopies(6, false)).quick(true);
        assertEquals(RewardOpening.end(plain), RewardOpening.end(none));
        assertEquals(RewardOpening.summaryAt(6) + RewardOpening.SUM, RewardOpening.end(none), "without a rare item nothing changes");
        assertTrue(RewardOpening.rareLandings(none).isEmpty());
    }

    @Test void defaultRunsOneSecondLongerThanTheQuickTick() {
        for (int items : new int[] {1, 6, 21}) {
            var quick = spec(items, false); var slow = quick.quick(false);
            assertEquals(RewardOpening.end(quick) + RewardOpening.LONGER, RewardOpening.end(slow), 1, items + " items");
            // stretched evenly: the same beat lands at the same share of the run, no pause
            for (long t = 0; t <= RewardOpening.end(quick); t += 50) {
                long ts = Math.round(t * (RewardOpening.end(slow) / (double) RewardOpening.end(quick)));
                assertEquals(RewardOpening.windowHeight(quick, t), RewardOpening.windowHeight(slow, ts), 1, "height at " + t);
            }
            var r = quick.reduced() ? quick : RewardOpening.compose(quick.card(), quick.others(), LEFT, TOP, W, PH - 10, quick.fromWells(), quick.chips(), quick.kinds(), true);
            assertEquals(RewardOpening.FADE, RewardOpening.end(r)); assertEquals(RewardOpening.FADE, RewardOpening.end(r.quick(true)), "reduced motion overrides both");
        }
    }

    @Test void nothingRectangularBehindTheBurst() {
        for (var sp : new RewardOpening.Spec[] {spec(9, false), spec(9, false).quick(false), rareSpec(6, 1)}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
            long from = Math.round((RewardOpening.CHARGE - 30) * (RewardOpening.end(sp) / (double) RewardOpening.quickEnd(sp))), to = Math.round((RewardOpening.SPLIT + 360) * (RewardOpening.end(sp) / (double) RewardOpening.quickEnd(sp)));
            for (long t = 0; t <= to; t += 5) {
                var rec = new Recorder(); RewardOpening.paint(rec, pal, sp, t, t);
                for (var r : rec.fills) {
                    boolean big = r[2] - r[0] > 30 && r[3] - r[1] > 20;
                    assertFalse(big && (t < 300 || t >= from), "t=" + t + ": a body-sized rectangle " + java.util.Arrays.toString(r));
                }
            }
        }
    }

    @Test void theChestIsOneContinuousSpriteThroughTheOpen() {
        for (var sp : new RewardOpening.Spec[] {spec(9, false), spec(9, false).quick(false)}) {
            RewardOpening.Sprite last = null;
            for (long t = 0; t <= RewardOpening.end(sp); t += 16) {
                var chests = RewardOpening.paint(new Recorder(), SaoPalette.DARK, sp, t, 0).stream().filter(x -> x.item() == -1 || x.item() == RewardOpening.OPEN_CHEST).toList();
                assertEquals(1, chests.size(), "exactly one chosen chest at t=" + t);
                var c = chests.get(0);
                if (last != null) {
                    assertTrue(Math.abs(c.scale() - last.scale()) < .25F, "t=" + t + " scale jumps " + last.scale() + " -> " + c.scale());
                    assertTrue(Math.hypot(c.cx() - last.cx(), c.cy() - last.cy()) < 14, "t=" + t + " position jumps");
                    assertFalse(last.item() == RewardOpening.OPEN_CHEST && c.item() == -1, "never closes again");
                }
                last = c;
            }
            assertEquals(RewardOpening.EMBLEM_SCALE, last.scale(), 1e-3, "ends as the emblem");
        }
    }

    @Test void aRareWellIsGoldFromStartToEnd() {
        var sp = rareSpec(6, 1); var well = sp.wells().get(1); float wx = well[0] + 8, wy = well[1] + 8;
        int gold = RewardOpening.GOLD & 0xFFFFFF;
        for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) for (long t = 1150; t <= RewardOpening.end(sp); t += 10) {
            var rec = new Recorder(); RewardOpening.paint(rec, pal, sp, t, t);
            float x0 = 1e9F, x1 = -1e9F, y0 = 1e9F, y1 = -1e9F; // gold marks round the well: their extent must ring it
            for (int i = 0; i < rec.marks.size(); i++) {
                var m = rec.marks.get(i); float mx = (m[0] + m[2]) / 2, my = (m[1] + m[3]) / 2;
                if ((rec.colors.get(i) & 0xFFFFFF) == gold && Math.hypot(mx - wx, my - wy) < 13) { x0 = Math.min(x0, m[0]); x1 = Math.max(x1, m[2]); y0 = Math.min(y0, m[1]); y1 = Math.max(y1, m[3]); }
            }
            assertTrue(x1 - x0 > 16 && y1 - y0 > 16, "rare well gold at t=" + t);
        }
    }

    /** The frames either side of the lid swap and the swap frame itself sit under a white-out of at least .85 over the whole chest. */
    @Test void theLidSwapHidesUnderTheFlash() {
        for (var sp : new RewardOpening.Spec[] {spec(9, false), spec(9, false).quick(false), rareSpec(6, 1)}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
            long swap = -1; // the first 30 fps frame that shows the open model
            for (long f = 0; swap < 0; f++) {
                long t = f * 1000 / 30;
                if (RewardOpening.paint(new Recorder(), pal, sp, t, 0).stream().anyMatch(x -> x.item() == RewardOpening.OPEN_CHEST)) { swap = f; }
            }
            for (long f = swap - 1; f <= swap + 1; f++) {
                long t = f * 1000 / 30; var rec = new Recorder();
                var c = RewardOpening.paint(new Recorder(), pal, sp, t, 0).stream().filter(x -> x.item() == -1 || x.item() == RewardOpening.OPEN_CHEST).findFirst().orElseThrow();
                RewardOpening.over(rec, pal, sp, t, 0);
                float h = 9 * c.scale(); // the model's bounds round its centre
                for (float[] pt : new float[][] {{c.cx(), c.cy()}, {c.cx() - h, c.cy() - h}, {c.cx() + h, c.cy() - h}, {c.cx() - h, c.cy() + h}, {c.cx() + h, c.cy() + h}}) {
                    double clear = 1;
                    for (int i = 0; i < rec.polys.size(); i++) {
                        int col = rec.polyColors.get(i); if ((col & 0xFFFFFF) != 0xFFFFFF) { continue; }
                        if (inside(rec.polys.get(i), pt[0], pt[1])) { clear *= 1 - (col >>> 24) / 255.0; }
                    }
                    assertTrue(1 - clear >= .85, "frame " + f + " (swap " + swap + ") white-out " + (1 - clear) + " at " + java.util.Arrays.toString(pt));
                }
            }
        }
    }
    private static boolean inside(float[] xy, float x, float y) {
        boolean in = false; int n = xy.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float xi = xy[2 * i], yi = xy[2 * i + 1], xj = xy[2 * j], yj = xy[2 * j + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) { in = !in; }
        }
        return in;
    }

    // ---- 选择 → staged card → 长按宝箱开启 ----
    @Test void theStagedCardWaitsWithoutTheHold() {
        var sp = spec(9, false).staged(true);
        assertEquals(RewardOpening.LIFT, RewardOpening.chargeTime(0)); assertEquals(RewardOpening.BURST, RewardOpening.chargeTime(1));
        for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) for (long now = 0; now <= 8000; now += 40) {
            var rec = new Recorder(); long lift = Math.min(now, RewardOpening.LIFT);
            var sprites = RewardOpening.staged(rec, pal, sp, lift, false, 0, 0, now >= RewardOpening.LIFT ? "长按宝箱开启" : null, now, now);
            assertTrue(sprites.stream().noneMatch(x -> x.item() == RewardOpening.OPEN_CHEST), "no burst without the hold (" + now + ")");
            if (now >= RewardOpening.OUT) { assertTrue(sprites.stream().noneMatch(x -> x.item() >= 0), "no items fly without the hold (" + now + ")"); }
            assertEquals(1, sprites.stream().filter(x -> x.item() == -1).count(), "the closed chest stands on the card");
            for (var m : rec.marks) { assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + PH - 66, "staged mark at " + now + " " + java.util.Arrays.toString(m)); }
            if (now >= 2 * RewardOpening.LIFT) {
                var c = sprites.stream().filter(x -> x.item() == -1).findFirst().orElseThrow();
                assertEquals(sp.cx(), c.cx(), .01, "waits in the middle");
                assertTrue(RewardOpening.onLifted(sp, c.cx(), c.cy()), "the chest is inside the hold area");
            }
        }
        assertFalse(RewardOpening.onLifted(sp, LEFT + 20, TOP + PH - 50), "the bottom buttons are not the hold area");
    }

    @Test void holdingDrivesTheCharge() {
        var sp = spec(9, false).staged(true);
        float idle = RewardOpening.staged(new Recorder(), SaoPalette.DARK, sp, RewardOpening.LIFT, false, 0, 0, null, 0, 0).get(0).scale();
        float full = RewardOpening.staged(new Recorder(), SaoPalette.DARK, sp, RewardOpening.LIFT, false, 1, 1, null, 0, 0).stream().filter(x -> x.item() == -1).findFirst().orElseThrow().scale();
        assertTrue(full > idle * 1.15F, "the chest pumps as the hold charges: " + idle + " -> " + full);
        var half = new Recorder(); RewardOpening.staged(half, SaoPalette.DARK, sp, RewardOpening.LIFT, false, .5F, .5F, null, 0, 0);
        var none = new Recorder(); RewardOpening.staged(none, SaoPalette.DARK, sp, RewardOpening.LIFT, false, 0, 0, null, 0, 0);
        assertTrue(half.polys.size() > none.polys.size(), "ring segments light with the hold");
    }

    @Test void theStagedOpeningStartsAtTheBurst() {
        for (int items : new int[] {1, 9, 21}) {
            var quick = spec(items, false).staged(true); var slow = quick.quick(false);
            assertEquals(RewardOpening.BURST, RewardOpening.quickTime(quick, 0), "the hold played the charge: the burst is first");
            assertEquals(RewardOpening.quickEnd(quick) - RewardOpening.BURST, RewardOpening.end(quick));
            assertEquals(RewardOpening.end(quick) + RewardOpening.LONGER, RewardOpening.end(slow), 1, "the default still runs its extra second");
            assertEquals(Math.round(quick.startHeight()), RewardOpening.windowHeight(quick, 0), "full window at the burst");
            assertEquals(Math.round(quick.finalHeight()), RewardOpening.windowHeight(slow, RewardOpening.end(slow)));
            for (var sp : new RewardOpening.Spec[] {quick, slow}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) for (long t = 0; t <= RewardOpening.end(sp); t += 10) {
                var rec = new Recorder(); RewardOpening.paint(rec, pal, sp, t, t); int wh = RewardOpening.windowHeight(sp, t);
                for (var m : rec.marks) { assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + wh + .5F, "staged opening t=" + t + " mark " + java.util.Arrays.toString(m)); }
            }
            var last = RewardOpening.paint(new Recorder(), SaoPalette.LIGHT, slow, RewardOpening.end(slow), 0);
            assertEquals(items, last.stream().filter(x -> x.item() >= 0 && x.count() && x.scale() == 1F).count(), "every item settled");
            // the chest carries on from the full charge without a jump
            var held = RewardOpening.staged(new Recorder(), SaoPalette.DARK, quick, RewardOpening.LIFT, false, 1, 1, null, 0, 0).stream().filter(x -> x.item() == -1).findFirst().orElseThrow();
            var first = RewardOpening.paint(new Recorder(), SaoPalette.DARK, quick, 0, 0).stream().filter(x -> x.item() == -1).findFirst().orElseThrow();
            assertEquals(held.scale(), first.scale(), .02); assertEquals(held.cy(), first.cy(), 3);
        }
        var reduced = RewardOpening.compose(spec(9, false).card(), spec(9, false).others(), LEFT, TOP, W, PH - 10, spec(9, false).fromWells(), spec(9, false).chips(), spec(9, false).kinds(), true).staged(true);
        assertEquals(RewardOpening.FADE, RewardOpening.end(reduced), "reduced motion: a short fade after the hold");
    }

    @Test void wellsLightInTurn() {
        assertEquals(0, RewardChestPaint.wellLight(0, 0));
        assertTrue(RewardChestPaint.wellLight(0, 300) > RewardChestPaint.wellLight(3, 300));
        assertEquals(1, RewardChestPaint.wellLight(20, 2000));
    }

    private static final class Recorder implements SaoSurface {
        final List<float[]> marks = new ArrayList<>(), fills = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>(), polyColors = new ArrayList<>(); final List<float[]> polys = new ArrayList<>();
        @Override public void fill(float x0, float y0, float x1, float y1, int argb) { if ((argb >>> 24) > 2 && x1 > x0 && y1 > y0) { marks.add(new float[] {x0, y0, x1, y1}); colors.add(argb); fills.add(new float[] {x0, y0, x1, y1}); } }
        @Override public void poly(int argb, float... xy) {
            if ((argb >>> 24) <= 2) { return; } colors.add(argb); polys.add(xy.clone()); polyColors.add(argb);
            float a = 1e9F, b = 1e9F, c = -1e9F, d = -1e9F;
            for (int i = 0; i + 1 < xy.length; i += 2) { a = Math.min(a, xy[i]); c = Math.max(c, xy[i]); b = Math.min(b, xy[i + 1]); d = Math.max(d, xy[i + 1]); }
            marks.add(new float[] {a, b, c, d});
        }
        @Override public void text(String text, float x, float y, int argb) { if (!text.isEmpty()) { marks.add(new float[] {x, y, x + textWidth(text), y + 8}); colors.add(argb); } }
        @Override public int textWidth(String text) { int w = 0; for (char ch : text.toCharArray()) { w += ch > 0x2E80 ? 9 : 6; } return w; }
    }
}
