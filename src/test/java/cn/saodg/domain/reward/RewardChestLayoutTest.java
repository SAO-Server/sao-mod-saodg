package cn.saodg.domain.reward;

import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class RewardChestLayoutTest {
    @Test void cornersStayFixedAsOneThroughFiveTiersUnlockAndOnlyTheFifthUsesCenter() {
        for (int count = 1; count <= 5; count++) {
            var positions = new HashSet<String>();
            for (int tier = 0; tier < count; tier++) {
                var slot = RewardChestLayout.slot(tier, 180);
                assertTrue(positions.add(slot.x() + ":" + slot.z()));
                if (tier < 4) {
                    assertEquals(RewardChestLayout.HALF_SIDE, Math.abs(slot.x()));
                    assertEquals(RewardChestLayout.HALF_SIDE, Math.abs(slot.z()));
                } else {
                    assertEquals(0, slot.x()); assertEquals(0, slot.z()); assertEquals(180, slot.yaw());
                }
            }
        }
        assertThrows(IllegalArgumentException.class, () -> RewardChestLayout.slot(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> RewardChestLayout.slot(5, 0));
    }

    @Test void allCornerFrontsPointExactlyToTheCenterWithRoomForTheLargestOpenCases() {
        for (int tier = 0; tier < 4; tier++) {
            var slot = RewardChestLayout.slot(tier, 0);
            double radians = Math.toRadians(slot.yaw()), length = Math.hypot(slot.x(), slot.z());
            assertEquals(-slot.x() / length, -Math.sin(radians), 1e-6);
            assertEquals(-slot.z() / length, Math.cos(radians), 1e-6);
            // Each reserved open-case half-width is at most .85 * 1.8 blocks.
            assertTrue(Math.abs(slot.x()) > 2 * .85 * 1.8);
            assertTrue(Math.abs(slot.z()) > 2 * .85 * 1.8);
        }
        double x = 0, z = 0;
        for (int tier = 0; tier < 4; tier++) { var slot = RewardChestLayout.slot(tier, 0); x += slot.x(); z += slot.z(); }
        assertEquals(0, x); assertEquals(0, z);
    }
}
