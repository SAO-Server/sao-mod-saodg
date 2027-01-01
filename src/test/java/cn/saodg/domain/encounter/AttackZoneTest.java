package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class AttackZoneTest {
    private static final double EDGE = 1.0E-4;

    @Test void enemyZonesMatchTheServerHitTestInEveryDirection() {
        var random = new Random(41);
        for (var role : EnemyBehavior.Role.values()) {
            for (double halfAngle : new double[] {15, 50, 90}) {
                var behavior = new EnemyBehavior(role, 20, 30, 8, 3.25, .65, halfAngle, 1, .2, false); var zone = AttackZone.of(behavior);
                for (int i = 0; i < 20000; i++) {
                    double facing = random.nextDouble() * Math.PI * 2, fx = Math.sin(facing), fz = Math.cos(facing);
                    double x = random.nextDouble() * 10 - 5, z = random.nextDouble() * 10 - 5;
                    double distance = zone.distance(z * fx - x * fz, x * fx + z * fz);
                    if (Math.abs(distance) < EDGE) { continue; }
                    assertEquals(behavior.contains(x, z, fx, fz), distance < 0, role + " half angle " + halfAngle + " at " + x + "," + z);
                }
            }
        }
    }
    @Test void bossZonesMatchTheServerHitTest() {
        var definition = new BossDefinition("test", 500, 10, .7F, .35F, 2, 40, 6, 1200, 30, 80, 70, 60, 6, 5, 6, 1.5);
        var random = new Random(7);
        for (int i = 0; i < 40000; i++) {
            double facing = random.nextDouble() * Math.PI * 2, fx = Math.sin(facing), fz = Math.cos(facing);
            double x = random.nextDouble() * 18 - 9, z = random.nextDouble() * 18 - 9, side = z * fx - x * fz, along = x * fx + z * fz;
            for (int kind = 0; kind < 2; kind++) {
                double distance = AttackZone.of(definition, kind, 0).distance(side, along); if (Math.abs(distance) < EDGE) { continue; }
                assertEquals(definition.cadence().contains(kind, x, z, fx, fz, definition), distance < 0, "kind " + kind + " at " + x + "," + z);
            }
            double lane = AttackZone.of(definition, 2, 4.5).distance(side, along); if (Math.abs(lane) < EDGE) { continue; }
            assertEquals(SentinelCadence.chargeContains(x, z, fx, fz, 4.5, definition.chargeWidth()), lane < 0, "charge at " + x + "," + z);
        }
    }
    @Test void outlineFollowsTheEdgeWithoutGapsAndTheSweepEndsThere() {
        for (var zone : new AttackZone[] {AttackZone.circle(5), new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)),
                new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35)), new AttackZone(AttackZone.Shape.LANE, 5, .65)}) {
            var points = zone.outline(.4); double furthest = 0;
            for (int i = 0; i < points.size(); i++) {
                var from = points.get(i); var to = points.get((i + 1) % points.size());
                assertEquals(0, zone.distance(from[0], from[1]), 1.0E-6, zone + " point " + i);
                assertTrue(Math.hypot(to[0] - from[0], to[1] - from[1]) <= .4 + 1.0E-6, zone + " gap after " + i);
                furthest = Math.max(furthest, zone.sweep(from[0], from[1]));
            }
            assertEquals(1, furthest, 1.0E-6, "The sweep must reach the far edge exactly at impact: " + zone);
        }
    }
    @Test void malformedZonesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> AttackZone.circle(0));
        assertThrows(IllegalArgumentException.class, () -> AttackZone.circle(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> AttackZone.circle(33));
        assertThrows(IllegalArgumentException.class, () -> new AttackZone(AttackZone.Shape.LANE, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> new AttackZone(AttackZone.Shape.CONE, 5, 4));
        assertThrows(IllegalArgumentException.class, () -> AttackZone.circle(3).outline(0));
    }
}
