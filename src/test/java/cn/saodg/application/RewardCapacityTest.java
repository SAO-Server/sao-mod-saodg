package cn.saodg.application;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RewardCapacityTest {
    @Test void limitsOnlyUnfinishedQueuesAndReservations() {
        assertTrue(RewardService.canReserve(0, 0, 4, 4, true));
        assertFalse(RewardService.canReserve(9999, 0, 1, 0, false));
        assertTrue(RewardService.canReserve(0, 10000, 1, 0, false), "a standalone server has no external delivery queue");
        assertFalse(RewardService.canReserve(0, 9999, 1, 0, true));
        assertFalse(RewardService.canReserve(-1, 0, 1, 0, false));
    }
}
