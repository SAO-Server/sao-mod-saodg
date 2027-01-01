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
    @Test void aSealDischargesAlongItsOwnCellWalls() {
        var zone = AttackZone.circle(5); var walls = ZoneShapes.walls(zone, .62); int far = 0;
        for (int seed = 0; seed < 10; seed++) {
            var bolts = ZoneShapes.bolts(zone, walls, 9, seed); assertTrue(bolts.size() >= 7, "Bolts " + bolts.size());
            for (var bolt : bolts) {
                for (int i = 1; i < bolt.size(); i++) { var a = bolt.get(i - 1); var b = bolt.get(i); assertTrue(walls.stream().anyMatch(wall -> joins(wall, a, b) || joins(wall, b, a)), "Only along a wall"); }
                var end = bolt.get(bolt.size() - 1); assertTrue(zone.distance(end[0], end[1]) < 0); if (Math.hypot(end[0], end[1]) > 3.5) { far++; }
            }
            var seams = ZoneShapes.seams(zone, bolts); assertEquals(bolts.stream().mapToInt(bolt -> bolt.size() - 1).sum(), seams.size(), "Burnt in all the way, without a gap");
            for (var seam : seams) { assertTrue(zone.distance(seam.toSide(), seam.toAlong()) < 0 && seam.width() >= seam.toWidth() - .04 && seam.toWidth() > 0); }
        }
        assertTrue(far > 50, "Most of them reach the edge: " + far); assertTrue(ZoneShapes.bolts(zone, List.of(), 9, 1).isEmpty());
    }
    private static boolean joins(ZoneShapes.Wall wall, double[] a, double[] b) { return Math.hypot(wall.side() - a[0], wall.along() - a[1]) < .02 && Math.hypot(wall.toSide() - b[0], wall.toAlong() - b[1]) < .02; }
    private static double reach(AttackZone zone) { return ZoneShapes.cracks(zone, 4).stream().mapToDouble(crack -> Math.hypot(crack.toSide(), crack.toAlong())).max().orElse(0); }
}
