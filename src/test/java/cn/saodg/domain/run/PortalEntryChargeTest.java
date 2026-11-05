package cn.saodg.domain.run;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PortalEntryChargeTest {
    @Test void duplicateBlocksCannotAccelerateThreeSecondContact() {
        var charge = new PortalEntryCharge();
        for (int tick = 100; tick < 160; tick++) {
            var progress = charge.touch(tick);
            assertFalse(progress.complete());
            assertEquals((160 - tick + 19) / 20, progress.secondsRemaining());
            assertEquals(tick % 20 == 0, progress.announce());
            for (int block = 0; block < 6; block++) { assertNull(charge.touch(tick)); }
        }
        assertTrue(charge.touch(160).complete());
    }

    @Test void leavingForOneTickResetsAllProgress() {
        var charge = new PortalEntryCharge();
        for (int tick = 0; tick < 60; tick++) { charge.touch(tick); }
        assertFalse(charge.expired(60));
        assertTrue(charge.expired(61));
        var resumed = charge.touch(61);
        assertTrue(resumed.started());
        assertEquals(3, resumed.secondsRemaining());
        assertFalse(resumed.complete());
    }

    @Test void membersCannotPoolContactTimeAndClockRewindResets() {
        var first = new PortalEntryCharge(); var second = new PortalEntryCharge();
        for (int tick = 0; tick < 60; tick++) {
            assertFalse((tick % 2 == 0 ? first : second).touch(tick).complete());
        }
        assertTrue(first.touch(0).started());
        assertFalse(first.touch(1).complete());
    }
}
