package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 再开一次: 跳过动画 on → a click shows a confirm and nothing goes until 开启; off → the 1 s long press, a click alone does nothing. */
class ReopenGateTest {
    @Test void skipOnClickShowsConfirmAndSendsNothingUntilOpen() {
        var gate = new ReopenGate(); int sent = 0;
        gate.press(0, true); gate.release(40);
        assertTrue(gate.confirming(), "a single click opens the confirm");
        for (long t = 0; t < 5000; t += 16) { if (gate.update(t)) { sent++; } }
        assertEquals(0, sent, "nothing sent while the confirm waits");
        assertEquals(0, gate.progress(5000), "no hold ring with the confirm");
        assertTrue(gate.confirm(), "开启 sends"); assertFalse(gate.confirming());
        assertFalse(gate.confirm(), "only once");
    }

    @Test void cancelSendsNothing() {
        var gate = new ReopenGate(); gate.press(0, true); gate.cancel();
        assertFalse(gate.confirming()); assertFalse(gate.confirm(), "取消 / Esc / a click away: nothing sent");
        for (long t = 0; t < 3000; t += 16) { assertFalse(gate.update(t)); }
    }

    @Test void skipOffClickAloneDoesNothingAndAFullHoldFiresOnce() {
        var gate = new ReopenGate(); int sent = 0;
        gate.press(0, false); gate.release(80);
        for (long t = 0; t < 3000; t += 16) { if (gate.update(t)) { sent++; } }
        assertFalse(gate.confirming(), "no confirm with 跳过动画 off"); assertEquals(0, sent, "a click alone sends nothing");
        gate.press(5000, false);
        for (long t = 5000; t < 5000 + HoldToOpen.HOLD; t += 16) { if (gate.update(t)) { sent++; } }
        assertEquals(0, sent, "nothing before 1 s");
        if (gate.update(5000 + HoldToOpen.HOLD)) { sent++; }
        for (long t = 6000; t < 8000; t += 16) { if (gate.update(t)) { sent++; } }
        assertEquals(1, sent, "the 1 s hold fires once");
        assertFalse(gate.confirm());
    }
}
