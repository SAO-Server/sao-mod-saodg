package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 选择 stages and sends nothing; a full 1 s hold on the lifted chest sends once; an early release rewinds; 返回 puts the cards back. */
class ChestStageTest {
    private static final long L = RewardOpening.LIFT;

    @Test void skipModeSendKeepsTheClaimWindowHeightUntilTheGrant() {
        int panel = 294, before = RewardChestPaint.claimWindowHeight(panel, 0);
        // 跳过动画 on, 选择 sent: the request is out and waiting; no waiting line, so no step in the window
        assertFalse(ChestStage.claimNoticeShown(true, true, false), "no pending line while 跳过动画's request is out");
        int waitingHeight = RewardChestPaint.claimWindowHeight(panel, ChestStage.claimNoticeShown(true, true, false) ? 1 : 0);
        assertEquals(before, waitingHeight, "the window keeps the height it had at 选择");
        assertTrue(ChestStage.claimNoticeShown(true, true, true), "a request the server never answers still shows the timeout notice");
        assertTrue(ChestStage.claimNoticeShown(true, false, false), "a refusal or other notice after the answer still shows");
        assertTrue(ChestStage.claimNoticeShown(false, true, false), "other claims keep their waiting line");
        assertEquals(panel - RewardChestPaint.TRIM, before); assertEquals(panel - 10, RewardChestPaint.claimWindowHeight(panel, 1)); assertEquals(panel, RewardChestPaint.claimWindowHeight(panel, 2));
    }

    @Test void chooseSendsNothingAndStages() {
        var stage = new ChestStage(); stage.choose(0, false);
        assertTrue(stage.staged()); assertEquals(0, stage.lift(0)); assertEquals(L / 2, stage.lift(L / 2)); assertEquals(L, stage.lift(5000));
        assertFalse(stage.ready(L - 1), "not before the card has lifted"); assertTrue(stage.ready(L));
        for (long t = 0; t <= 10_000; t += 16) { assertFalse(stage.fire(t), "the staged card waits: nothing sent at " + t); assertEquals(0, stage.charge(t)); }
        assertTrue(stage.hint(10_000), "长按宝箱开启 shows while it waits");
        stage.choose(10_000, false); assertEquals(L, stage.lift(10_000), "a second 选择 does not restart the lift");
    }

    @Test void holdOnTheCardFiresOnceAtOneSecond() {
        var stage = new ChestStage(); stage.choose(0, false); int sent = 0;
        stage.press(L - 50); assertFalse(stage.holding(), "a press during the lift is ignored");
        stage.press(1000); assertFalse(stage.hint(1000), "the hint hides while holding");
        for (long t = 1000; t < 2000; t += 16) { if (stage.fire(t)) { sent++; } }
        assertEquals(0, sent, "nothing before 1 s");
        assertEquals(.5F, stage.charge(1500), 1e-3, "charge is the hold, linear");
        assertEquals(.5F, stage.ring(1500), 1e-3, "the ring fills with the hold, linear, so it is full only at 1 s");
        if (stage.fire(2000)) { sent++; }
        for (long t = 2000; t < 4000; t += 16) { if (stage.fire(t)) { sent++; } }
        stage.press(3000); stage.release(3100);
        assertEquals(1, sent, "exactly one request, at 1000 ms");
        assertTrue(stage.sent()); assertEquals(1, stage.charge(4000)); assertFalse(stage.back(4000), "返回 does nothing once sent");
        stage.reset(); assertFalse(stage.staged());
    }

    @Test void earlyReleaseRewindsAndSendsNothing() {
        var stage = new ChestStage(); stage.choose(0, false); int sent = 0;
        stage.press(1000);
        for (long t = 1000; t <= 1900; t += 16) { if (stage.fire(t)) { sent++; } }
        float at = stage.charge(1900); stage.release(1900);
        for (long t = 1900; t < 6000; t += 16) { if (stage.fire(t)) { sent++; } }
        assertEquals(0, sent, "released at 0.9 s: nothing sent");
        assertEquals(at, stage.charge(1900), 1e-3, "no jump on release");
        assertEquals(0, stage.charge(1900 + HoldToOpen.REWIND), 1e-3, "the charge rewinds");
        assertTrue(stage.hint(6000), "and the card waits again");
        stage.press(6000); for (long t = 6000; t <= 7020; t += 20) { if (stage.fire(t)) { sent++; } }
        assertEquals(1, sent, "a fresh full hold still opens it");
    }

    @Test void backUnstages() {
        var stage = new ChestStage(); stage.choose(0, false); stage.press(1000);
        assertTrue(stage.back(1200)); assertFalse(stage.holding(), "返回 drops the hold");
        assertTrue(stage.returning()); assertEquals(L, stage.lift(1200)); assertEquals(L - 100, stage.lift(1300), "the lift runs backwards");
        stage.press(1300); for (long t = 1200; t < 5000; t += 16) { assertFalse(stage.fire(t), "nothing sent while going back"); if (stage.settleBack(t)) { break; } }
        assertFalse(stage.staged(), "the cards are back");
        stage.choose(6000, false); stage.back(6100); assertEquals(100, stage.lift(6100)); stage.choose(6150, false);
        assertEquals(50, stage.lift(6150), "选择 again mid-return lifts from where it stands"); assertFalse(stage.returning());
    }

    @Test void selectWithSkipOnSendsAtOnceWithoutStaging() {
        var stage = new ChestStage();
        assertTrue(stage.select(0, true, false), "跳过动画 on: 选择 sends right away");
        assertFalse(stage.staged(), "no lift, no wait"); assertFalse(stage.ready(5000));
        stage.press(1000); for (long t = 0; t < 5000; t += 16) { assertFalse(stage.fire(t), "no hold to send it a second time"); }
        var off = new ChestStage();
        assertFalse(off.select(0, false, false), "off: 选择 sends nothing"); assertTrue(off.staged(), "it stages the card for the hold");
    }

    @Test void reducedMotionStillNeedsTheHold() {
        var stage = new ChestStage(); stage.choose(0, true);
        assertEquals(L, stage.lift(0), "no lift animation"); assertTrue(stage.ready(0));
        for (long t = 0; t < 3000; t += 16) { assertFalse(stage.fire(t)); }
        stage.press(3000); assertFalse(stage.fire(3999)); assertTrue(stage.fire(4000), "the hold is still required");
        var other = new ChestStage(); other.choose(0, true); other.back(10); assertTrue(other.settleBack(10), "返回 is immediate");
    }
}
