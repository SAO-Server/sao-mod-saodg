package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** With a shader pack the warning is drawn from these shapes, so they must agree with the area the server tests. */
class ZoneShapesTest {
    private static final List<AttackZone> ZONES = List.of(AttackZone.circle(2.75), AttackZone.circle(5), new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)),
            new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35)), new AttackZone(AttackZone.Shape.LANE, 5, .8), new AttackZone(AttackZone.Shape.LANE, 9, 1.5));

    @Test void theDrawnEdgeIsTheEdgeOfTheAttackAndWidensOutwards() {
        for (var zone : ZONES) { for (var point : ZoneShapes.rim(zone)) {
            assertEquals(0, zone.distance(point[0], point[1]), .02, zone + " edge");
            assertTrue(zone.distance(point[0] + point[2] * .1, point[1] + point[3] * .1) > .03, zone + " outward at " + point[0] + "," + point[1]);
            assertTrue(zone.distance(point[0] - point[2] * .1, point[1] - point[3] * .1) < -.03, zone + " inward at " + point[0] + "," + point[1]);
        } }
    }
    @Test void latticeAndCracksStayInsideTheZone() {
        for (var zone : ZONES) {
            assertFalse(ZoneShapes.walls(zone, .62).isEmpty());
            for (var wall : ZoneShapes.walls(zone, .62)) { assertTrue(zone.distance(wall.side(), wall.along()) < 0 && zone.distance(wall.toSide(), wall.toAlong()) < 0, zone + " wall"); }
            for (int seed = 0; seed < 20; seed++) { for (var crack : ZoneShapes.cracks(zone, seed)) {
                assertTrue(zone.distance(crack.toSide(), crack.toAlong()) < 0, zone + " crack"); assertTrue(crack.from() >= 0 && crack.from() <= 1); assertTrue(crack.width() >= 0 && crack.toWidth() >= -1.0E-9);
            } }
        }
    }
    @Test void aBossSlamLeavesALargerScarThanASmallHit() {
        double boss = reach(AttackZone.circle(5)), small = reach(AttackZone.circle(2.75)); assertTrue(boss > 2.75, "Boss cracks reach most of the zone: " + boss); assertTrue(small < boss);
    }
    @Test void aThrustPloughsFurrowsDownItsLane() {
        var cracks = ZoneShapes.cracks(ZONES.get(4), 1); assertFalse(cracks.isEmpty()); assertTrue(reach(ZONES.get(4)) > 3.5);
        for (var crack : cracks) { assertTrue(crack.toAlong() > crack.along(), "They run the way the blade went"); }
    }
    private static double reach(AttackZone zone) { return ZoneShapes.cracks(zone, 4).stream().mapToDouble(crack -> Math.hypot(crack.toSide(), crack.toAlong())).max().orElse(0); }
}
