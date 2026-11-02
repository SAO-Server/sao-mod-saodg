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

    @Test void fadedTextNeverReachesTheFontsOpaqueAlpha() {
        // The game font draws alpha 0-3 fully opaque: faded text must stop at alpha 4, never pass through 1-3.
        for (float o = 0; o <= 1.0001F; o += .001F) {
            var rec = new Recorder(); var f = RewardOpening.faded(rec, o);
            f.text("普通档", 0, 0, 0xFF545252); f.text("珍藏档", 0, 0, 0x9aa4b4);
            for (int c : rec.colors) { assertTrue((c >>> 24) >= 4, "alpha " + (c >>> 24) + " at o=" + o); }
        }
        var rec = new Recorder(); RewardOpening.faded(rec, 1).text("x", 0, 0, 0x9aa4b4); assertEquals(0xFF9aa4b4, (int) rec.colors.get(0), "alpha-less colour stays opaque");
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
        for (var sp : new RewardOpening.Spec[] {spec(9, false), spec(9, false).quick(false), rareSpec(6, 1), spec(9, false).staged(true), spec(9, false).quick(false).staged(true)}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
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
        assertEquals(RewardOpening.LIFT, RewardOpening.chargeTime(0)); assertEquals(RewardOpening.BURST - 1, RewardOpening.chargeTime(1), "full charge stops short of the burst");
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
            assertEquals(RewardOpening.quickEnd(quick) - RewardOpening.BURST - RewardOpening.LEAD_Q + RewardOpening.LEAD_REAL, RewardOpening.end(quick), "the burst's first 35 quick ms play over 120 ms");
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

    /** The ring's last segment lights only at a full fill (James: "hold, and so the animation is 1 sec"). */
    @Test void theRingIsFullOnlyAtOneSecond() {
        var stage = new ChestStage(); stage.choose(0, false); stage.press(1000);
        for (long t = 1000; t < 2000; t += 1) { assertTrue(stage.ring(t) < 1, "ring not full at " + (t - 1000) + " ms"); stage.fire(t); }
        assertTrue(stage.fire(2000)); assertEquals(1, stage.ring(2000));
        var sp = spec(9, false).staged(true); int tone = SaoPalette.alpha(RewardChestPaint.glow(sp.tier()), .95F);
        java.util.function.Function<Float, Long> segs = r -> { var rec = new Recorder(); RewardOpening.staged(rec, SaoPalette.DARK, sp, RewardOpening.LIFT, false, .5F, r, null, 0, 0); return rec.polyColors.stream().filter(c -> c == tone).count(); };
        assertEquals(segs.apply(1F) - 1, segs.apply(.999F), "one segment short just before the end");
        assertEquals(segs.apply(1F) - 1, segs.apply(.99F), "and at 990 ms");
    }

    /** While the request is pending the chest holds its full charge: no ray, burst ring or flash before the grant, and none at the grant's first frame either. */
    @Test void nothingOfTheBurstBeforeTheGrant() {
        for (var sp : new RewardOpening.Spec[] {spec(9, false).staged(true), rareSpec(6, 1).staged(true).quick(false)}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
            var pending = new Recorder(); RewardOpening.staged(pending, pal, sp, RewardOpening.LIFT, false, 1, 1, null, 0, 0);
            assertEquals(0, pending.polys.stream().filter(xy -> xy.length == 6).count(), "no rays while pending");
            var grant = new Recorder(); RewardOpening.paint(grant, pal, sp, 0, 0);
            assertEquals(0, grant.polys.stream().filter(xy -> xy.length == 6).count(), "the rays rise from nothing at the grant");
            var later = new Recorder(); RewardOpening.paint(later, pal, sp, 200, 0);
            assertTrue(later.polys.stream().anyMatch(xy -> xy.length == 6), "then the burst plays");
        }
    }

    /** The grant has no step: the white-out over the chest rises from 0 over several frames, the window starts at the staged height, the footer fades. */
    @Test void theGrantHasNoStep() {
        for (var sp : new RewardOpening.Spec[] {spec(9, false).staged(true), spec(9, false).staged(true).quick(false), rareSpec(6, 1).staged(true)}) {
            float prev = RewardOpening.coverAlpha(sp, RewardOpening.quickTime(sp, 0)); assertEquals(0, prev, 1e-4, "no cover at the grant");
            for (int f = 1; f <= 8; f++) {
                float a = RewardOpening.coverAlpha(sp, RewardOpening.quickTime(sp, Math.round(f * 1000 / 30.0)));
                assertTrue(a - prev <= .45F, "frame " + f + ": cover " + prev + " -> " + a); prev = a;
            }
            assertEquals(Math.round(sp.startHeight()), RewardOpening.windowHeight(sp, 0), "the opening starts at the staged window's height");
            float band = -1; int frames = 0;
            for (long t = 0; t < 2000; t += 33) {
                var rec = new Recorder(); RewardOpening.footer(rec, SaoPalette.LIGHT, sp, t, PH, "返回", "关闭"); int wh = RewardOpening.windowHeight(sp, t);
                for (var m : rec.marks) { assertTrue(m[3] <= TOP + wh + .5F, "footer inside the window at " + t); }
                float o = rec.colors.isEmpty() ? 0 : (rec.colors.get(0) >>> 24) / 255F;
                if (band >= 0) { assertTrue(band - o <= .45F, "footer fades, not cut, at " + t + ": " + band + " -> " + o); }
                if (o > 0) { frames++; } band = o;
            }
            assertTrue(frames >= 4, "footer visible over " + frames + " frames");
            var first = new Recorder(); RewardOpening.footer(first, SaoPalette.LIGHT, sp, 0, PH, "返回", "关闭");
            assertTrue(first.marks.size() > 4, "band and buttons still there at the grant");
        }
    }

    /** 长按再开一次: the next opening keeps the result's height, the old result fades on the footer's curve, its chest stays until the white-out covers the swap. */
    @Test void openAgainHasNoStep() {
        for (var prev : new RewardOpening.Spec[] {spec(9, false), spec(6, false).staged(true).quick(false), rareSpec(6, 1)}) {
            var next = spec(9, false).again(prev.finalHeight()); var slow = next.quick(false);
            for (var sp : new RewardOpening.Spec[] {next, slow}) {
                assertEquals(Math.round(prev.finalHeight()), RewardOpening.windowHeight(sp, 0), "starts at the result's height");
                int last = RewardOpening.windowHeight(sp, 0);
                for (long t = 0; t <= RewardOpening.end(sp); t += 33) {
                    int wh = RewardOpening.windowHeight(sp, t); assertTrue(Math.abs(wh - last) <= 14, "no height step at " + t + ": " + last + " -> " + wh); last = wh;
                    for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
                        var rec = new Recorder(); RewardOpening.handover(rec, pal, prev, sp, t, t); RewardOpening.paint(rec, pal, sp, t, t);
                        for (var m : rec.marks) { assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + wh + .5F, "again t=" + t + " mark " + java.util.Arrays.toString(m)); }
                    }
                }
                assertEquals(Math.round(sp.finalHeight()), RewardOpening.windowHeight(sp, RewardOpening.end(sp)));
                // the old result fades out (no cut) and is gone once the footer curve ends
                float prevO = 1; int frames = 0;
                for (long t = 0; t < 1500; t += 33) {
                    var rec = new Recorder(); var handed = RewardOpening.handover(rec, SaoPalette.LIGHT, prev, sp, t, 0);
                    float o = rec.colors.stream().mapToInt(c -> c >>> 24).max().orElse(0) / 255F;
                    assertTrue(prevO - o <= .45F, "result fades at " + t + ": " + prevO + " -> " + o); prevO = o; if (o > 0) { frames++; }
                    boolean old = handed.stream().anyMatch(x -> x.item() == RewardOpening.OPEN_CHEST);
                    assertEquals(RewardOpening.priorChest(sp, t), old);
                    if (!old) { assertTrue(RewardOpening.coverAlpha(sp, RewardOpening.quickTime(sp, t)) >= .85F || RewardOpening.quickTime(sp, t) >= RewardOpening.SWAP, "the old chest leaves only under the white-out (" + t + ")"); }
                }
                assertTrue(frames >= 4, "old result visible over " + frames + " frames");
                assertTrue(RewardOpening.priorChest(sp, 0), "the result's chest is still there at the grant");
            }
        }
    }

    /** 跳过动画 is a mode: ticking or unticking it while an opening plays changes nothing on screen (it is for the next one). */
    @Test void tickingMidOpeningChangesNothing() {
        boolean[] store = {false}; var pref = new OpeningPreference(() -> store[0], v -> store[0] = v);
        var clock = new OpeningClock(spec(9, false).staged(true).quick(pref.quick())); // fixed at the grant
        var before = new ArrayList<String>(); for (long t = 0; t <= clock.end(); t += 50) { var r = new Recorder(); RewardOpening.paint(r, SaoPalette.DARK, clock.spec(), clock.time(t), t); before.add(r.marks.size() + ":" + r.colors.hashCode()); }
        pref.toggle(); assertTrue(pref.quick());
        var after = new ArrayList<String>(); for (long t = 0; t <= clock.end(); t += 50) { var r = new Recorder(); RewardOpening.paint(r, SaoPalette.DARK, clock.spec(), clock.time(t), t); after.add(r.marks.size() + ":" + r.colors.hashCode()); }
        assertEquals(before, after, "the opening in progress is unchanged");
        assertFalse(clock.spec().quick(), "still the default timing it started with");
    }

    private static RewardOpening.Leaving leaving() {
        return new RewardOpening.Leaving(List.of("基础奖励", "个人宝箱"), 1, null, "奖励预览", "选择", "关闭", List.of("处理中…"), PH);
    }
    /** 跳过动画 on: 选择 → straight into the flash. The first frame after the grant has no card, lift or charge; the cover rises from 0; the claim screen fades out; no step. */
    @Test void skipModeGoesStraightIntoTheFlash() {
        for (var base : new RewardOpening.Spec[] {spec(9, false), rareSpec(6, 1), spec(1, false)}) {
            var sp = base.quick(true).again(PH - 10); var l = leaving();
            int tone = SaoPalette.alpha(RewardChestPaint.glow(sp.tier()), .95F), dim = SaoPalette.mix(RewardChestPaint.glow(sp.tier()), 0xFF061424, .8F) & 0xFFFFFF;
            for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
                var first = new Recorder(); var sprites = RewardOpening.paint(first, pal, sp, 0, 0);
                assertEquals(0, first.polyColors.stream().filter(c -> c == tone).count(), "no charge ring");
                assertEquals(0, first.polyColors.stream().filter(c -> (c & 0xFFFFFF) == dim).count(), "no charge darkening");
                assertTrue(sprites.stream().noneMatch(x -> x.item() >= 0), "no items yet");
                assertTrue(RewardOpening.priorChest(sp, 0), "no lifted / pumped chest in the middle: it appears only under the white-out");
            }
            assertEquals(0, RewardOpening.coverAlpha(sp, RewardOpening.quickTime(sp, 0)), 1e-4, "the cover rises from 0");
            boolean white = false; for (long t = 0; t <= RewardOpening.LEAD_REAL; t += 8) { white |= RewardOpening.coverAlpha(sp, RewardOpening.quickTime(sp, t)) >= .85F; }
            assertTrue(white, "straight to the white flash");
            assertEquals(PH - 10, RewardOpening.windowHeight(sp, 0), "starts at the claim screen's height");
            // the claim screen fades out (cards' chests at their places, then shrinking), inside the window, no step
            var at0 = RewardOpening.leave(new Recorder(), SaoPalette.LIGHT, sp, l, 0, 0);
            assertEquals(3, at0.stream().filter(x -> x.item() < 0).count(), "the three cards' chests are still there at the grant");
            assertEquals(base.wells().size(), at0.stream().filter(x -> x.item() >= 0).count(), "and the preview items");
            float lastO = 1; int lastH = PH - 10, frames = 0;
            for (long t = 0; t <= RewardOpening.end(sp); t += 33) {
                int wh = RewardOpening.windowHeight(sp, t); float span = Math.abs(PH - 10 - sp.finalHeight());
                assertTrue(Math.abs(wh - lastH) <= Math.max(14, 1.6F * span * 33 / 420 + 1), "no height step at " + t + ": " + lastH + " -> " + wh); lastH = wh;
                for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
                    var rec = new Recorder(); RewardOpening.leave(rec, pal, sp, l, t, t); RewardOpening.paint(rec, pal, sp, t, t);
                    for (var m : rec.marks) { assertTrue(m[0] >= LEFT - 6 && m[2] <= LEFT + W + 6 && m[1] >= TOP + 24 && m[3] <= TOP + wh + .5F, "direct t=" + t + " mark " + java.util.Arrays.toString(m)); }
                }
                float o = RewardOpening.handoverAlpha(sp, t); assertTrue(lastO - o <= .45F, "fades, not cut, at " + t); if (o > 0) { frames++; } lastO = o;
            }
            assertTrue(frames >= 4, "claim screen fades over " + frames + " frames");
            assertTrue(RewardOpening.leave(new Recorder(), SaoPalette.DARK, sp, l, RewardOpening.footerReal(sp) + 1, 0).isEmpty(), "gone after the fade");
            var last = RewardOpening.paint(new Recorder(), SaoPalette.DARK, sp, RewardOpening.end(sp), 0);
            assertEquals(base.wells().size(), last.stream().filter(x -> x.item() >= 0 && x.count() && x.scale() == 1F).count(), "then the quick flights and the result");
        }
    }

    @Test void theAgainConfirmSitsBesideTheChestInsideTheWindow() {
        for (int n : new int[] {1, 9, 21}) for (var pal : new SaoPalette[] {SaoPalette.DARK, SaoPalette.LIGHT}) {
            var sp = spec(n, false); var rec = new Recorder(); var c = RewardOpening.confirmBox(sp);
            RewardOpening.confirm(rec, pal, sp, "再开一次", "150 珂尔", "开启", "取消", true, false, 0);
            for (var m : rec.marks) { assertTrue(m[0] >= LEFT && m[2] <= LEFT + W && m[1] >= TOP + 24 && m[3] <= TOP + sp.finalHeight(), n + " items: confirm mark " + java.util.Arrays.toString(m)); }
            assertTrue(c.box()[0] > sp.cx() + 38, "beside the chest, clear of its ring");
            assertTrue(c.onOk(c.ok()[0] + 2, c.ok()[1] + 2) && !c.onCancel(c.ok()[0] + 2, c.ok()[1] + 2) && c.inside(c.cancel()[0] + 2, c.cancel()[1] + 2));
        }
    }

    // ---- review 2 of the staged flow ----
    /** The first grant keeps the full 48/48 charge ring (the hold just completed it); it never drops back. */
    @Test void theFullRingStaysFullFromTheGrant() {
        for (var sp : new RewardOpening.Spec[] {spec(9, false).staged(true), spec(9, false).staged(true).quick(false)}) {
            int tone = SaoPalette.alpha(RewardChestPaint.glow(sp.tier()), .95F);
            for (long t = 0; RewardOpening.quickTime(sp, t) < RewardOpening.SPLIT; t += 8) {
                var rec = new Recorder(); RewardOpening.paint(rec, SaoPalette.DARK, sp, t, t);
                long segs = 0; for (int i = 0; i < rec.polys.size(); i++) { if (rec.polys.get(i).length == 8 && rec.polyColors.get(i) == tone) { segs++; } }
                assertTrue(segs >= 48, "t=" + t + ": " + segs + "/48 segments");
            }
        }
    }

    /** 再开一次's ring is linear and floored like the first: its last segment lights exactly at 1000 ms. */
    @Test void theAgainRingIsFullOnlyAtOneSecond() {
        var gate = new ReopenGate(); gate.press(0, false);
        for (long t = 0; t < 1000; t++) { assertTrue(gate.progress(t) < 1, "not full at " + t); gate.update(t); }
        assertEquals(.5F, gate.progress(500), 1e-3, "linear");
        var sp = spec(9, false); int lit = RewardChestPaint.HOLO;
        java.util.function.Function<Float, Long> segs = k -> { var rec = new Recorder(); RewardOpening.reopen(rec, SaoPalette.DARK, sp, "", k, 0); return rec.polyColors.stream().filter(c -> c == lit).count(); };
        assertEquals(segs.apply(1F) - 1, segs.apply(.999F), "one segment short at 999 ms");
    }

    /** 再开一次's grant: the charge ring, sparks and Light's dimming rise from 0 with the cover, not at full size in one frame. */
    @Test void theAgainGrantRisesFromNothing() {
        var plain = spec(9, false);
        for (var sp : new RewardOpening.Spec[] {plain.again(plain.finalHeight()), plain.again(plain.finalHeight()).quick(false)}) {
            int tone = SaoPalette.alpha(RewardChestPaint.glow(sp.tier()), .95F), dim = SaoPalette.mix(RewardChestPaint.glow(sp.tier()), 0xFF061424, .8F) & 0xFFFFFF;
            var first = new Recorder(); RewardOpening.paint(first, SaoPalette.LIGHT, sp, 0, 0);
            assertEquals(0, first.polyColors.stream().filter(c -> c == tone).count(), "no charge ring at the grant");
            assertEquals(0, first.polyColors.stream().filter(c -> (c & 0xFFFFFF) == dim).count(), "no Light dimming at the grant");
            java.util.function.LongFunction<Float> dimAt = t -> { var rec = new Recorder(); RewardOpening.paint(rec, SaoPalette.LIGHT, sp, t, t); float a = 0; for (int c : rec.polyColors) { if ((c & 0xFFFFFF) == dim) { a = Math.max(a, (c >>> 24) / 255F); } } return a; };
            float a1 = dimAt.apply(33), a2 = dimAt.apply(67), full = dimAt.apply(RewardOpening.LEAD_REAL + 10);
            assertTrue(full > 0, "then the dimming is there");
            assertTrue(a1 < full * .6F && a1 <= a2 && a2 <= full + 1e-3F, "the dimming rises over frames: " + a1 + ", " + a2 + ", " + full);
        }
        var staged = spec(9, false).staged(true); var rec = new Recorder(); RewardOpening.paint(rec, SaoPalette.DARK, staged, 0, 0);
        assertTrue(rec.polyColors.stream().anyMatch(c -> c == SaoPalette.alpha(RewardChestPaint.glow(staged.tier()), .95F)), "the first grant keeps its ring (it was already there)");
    }

    /** The old result's count labels fade with their items: drawn by the caller at handoverAlpha, which is there exactly while the items are. */
    @Test void oldCountLabelsFadeWithTheirItems() {
        var prev = spec(9, false); var sp = spec(9, false).again(prev.finalHeight()).quick(false); float last = 1;
        for (long t = 0; t < 1000; t += 16) {
            var handed = RewardOpening.handover(new Recorder(), SaoPalette.DARK, prev, sp, t, 0); float a = RewardOpening.handoverAlpha(sp, t);
            assertTrue(handed.stream().noneMatch(x -> x.count()), "no opaque vanilla labels");
            boolean items = handed.stream().anyMatch(x -> x.item() >= 0);
            assertEquals(a > .08F, items, "labels (alpha " + a + ") and items go together at " + t);
            assertTrue(last - a <= .3F, "labels fade at " + t); last = a;
        }
        assertEquals(1, RewardOpening.handoverAlpha(sp, 0), 1e-4);
    }

    /** 选择: the window eases from the claim screen's height to the staged one over the lift, and back on 返回. */
    @Test void theWindowEasesAtSelect() {
        var sp = spec(9, false).staged(true); float from = PH - RewardChestPaint.TRIM;
        assertEquals(Math.round(from), RewardOpening.stagedHeight(sp, from, 0), "no step at 选择");
        assertEquals(Math.round(sp.startHeight()), RewardOpening.stagedHeight(sp, from, RewardOpening.LIFT));
        int last = RewardOpening.stagedHeight(sp, from, 0);
        for (long l = 0; l <= RewardOpening.LIFT; l += 16) { int h = RewardOpening.stagedHeight(sp, from, l); assertTrue(h >= last && h - last <= 4, "eases at " + l); last = h; }
        var reduced = RewardOpening.compose(sp.card(), sp.others(), LEFT, TOP, W, PH - 10, sp.fromWells(), sp.chips(), sp.kinds(), true).staged(true);
        assertEquals(PH - 10, RewardOpening.stagedHeight(reduced, from, 0), "reduced motion: no animation");
    }

    /** The footer fade's real length is what the code says: LEAD_REAL + (FOOT_OUT - LEAD_Q) x stretch. */
    @Test void theFooterFadeTakesWhatTheCommentSays() {
        var quick = spec(9, false).staged(true); var slow = quick.quick(false);
        assertEquals(205, RewardOpening.footerReal(quick));
        assertTrue(RewardOpening.footerReal(slow) >= 230 && RewardOpening.footerReal(slow) <= 320, "default " + RewardOpening.footerReal(slow));
        for (var sp : new RewardOpening.Spec[] {quick, slow}) {
            long end = RewardOpening.footerReal(sp);
            var before = new Recorder(); RewardOpening.footer(before, SaoPalette.LIGHT, sp, end - 30, PH, "返回", "关闭"); assertFalse(before.marks.isEmpty());
            var after = new Recorder(); RewardOpening.footer(after, SaoPalette.LIGHT, sp, end + 1, PH, "返回", "关闭"); assertTrue(after.marks.isEmpty(), "gone at " + end + " ms");
        }
    }

    /** Click + 开启 (跳过动画 on) had no hold ring, so the handover shows none: no full cyan ring at the grant or after. */
    @Test void theConfirmHandoverHasNoHoldRing() {
        var prev = spec(9, false); var sp = spec(9, false).again(prev.finalHeight()).quick(true); int lit = RewardChestPaint.HOLO & 0xFFFFFF;
        java.util.function.ToLongFunction<Recorder> cyan = r -> r.polyColors.stream().filter(c -> (c & 0xFFFFFF) == lit).count();
        var bare = new Recorder(); RewardOpening.reopen(bare, SaoPalette.DARK, prev, "", 0, 0); // the result's idle ring, no fill
        var click = new Recorder(); RewardOpening.handover(click, SaoPalette.DARK, prev, sp, 0, 0, 0);
        var held = new Recorder(); RewardOpening.handover(held, SaoPalette.DARK, prev, sp, 0, 1, 0);
        assertEquals(cyan.applyAsLong(bare), cyan.applyAsLong(click), "after the confirm: only the idle ring, no filled segments");
        assertEquals(60, cyan.applyAsLong(held) - cyan.applyAsLong(click), "after the hold: its full ring, fading out with the result");
        for (long t = 0; t < 600; t += 16) { var r = new Recorder(); RewardOpening.handover(r, SaoPalette.DARK, prev, sp, t, 0, 0); assertTrue(cyan.applyAsLong(r) <= cyan.applyAsLong(bare), "no ring appears at " + t); }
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
