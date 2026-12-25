package cn.saodg.client.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HurtEdgeTest {
    /** Yaw 0 looks towards positive z, and west, negative x, is then on the right. */
    @Test void aBlowShowsOnTheSideItCameFrom() {
        assertEquals(0, HurtEdge.bearing(0, 1, 0), 1.0E-6); assertEquals(Math.PI / 2, HurtEdge.bearing(-1, 0, 0), 1.0E-6); assertEquals(-Math.PI / 2, HurtEdge.bearing(1, 0, 0), 1.0E-6); assertEquals(Math.PI, Math.abs(HurtEdge.bearing(0, -1, 0)), 1.0E-6);
    }
    @Test void itTurnsWithTheView() {
        for (float yaw = -720; yaw <= 720; yaw += 45) { double look = Math.toRadians(yaw); assertEquals(0, HurtEdge.bearing(-Math.sin(look), Math.cos(look), yaw), 1.0E-5, "Whoever is looked at strikes from ahead"); }
        assertEquals(-Math.PI / 2, HurtEdge.bearing(0, 1, 90), 1.0E-6, "Turned to the right, it is on the left");
    }
}
