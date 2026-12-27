package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CleaveTraceTest {
    private static final AttackZone CONE = new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35));

    private static CombatCue cue(CombatEffect.Style style, AttackZone zone) {
        return new CombatCue(new CombatEffect(CombatEffect.Kind.IMPACT, style, 7, 17, Vec3.ZERO,
                0, 1, zone, 0, 0), null, 0);
    }

    @Test void branchesCoolFromTheTipWithoutASecondPulse() {
        assertEquals(1, CleaveTrace.branchFade(1, 1.5F));
        assertEquals(1, CleaveTrace.branchFade(0, 4.5F));
        assertTrue(CleaveTrace.branchFade(1, 4.5F) < .02F);
        for (float fraction : new float[]{0, .3F, .7F, 1}) {
            for (int i = 1; i <= 27; i++) {
                assertTrue(CleaveTrace.branchFade(fraction, i / 3F) <= CleaveTrace.branchFade(fraction, (i - 1) / 3F));
            }
            assertEquals(0, CleaveTrace.branchFade(fraction, 9));
        }
    }

    @Test void onlyTheLandedCleaveReplacesTheBossFloor() {
        var cue = cue(CombatEffect.Style.BOSS, CONE);
        assertNotNull(cue.cleave);
        assertTrue(cue.bladeTrace());
        assertFalse(cue.swept());
        var hit = cue.effect;
        for (var kind : new CombatEffect.Kind[]{CombatEffect.Kind.BLOCK, CombatEffect.Kind.WINDUP, CombatEffect.Kind.BREAK}) {
            var stopped = new CombatCue(hit.as(kind, 24), null, 0);
            assertFalse(stopped.bladeTrace());
            assertNull(stopped.cleave);
        }
        var sweep = cue(CombatEffect.Style.HEAVY, CONE);
        assertTrue(sweep.swept() && sweep.bladeTrace());
        assertNull(sweep.cleave);
        assertFalse(cue(CombatEffect.Style.BOSS, AttackZone.circle(5)).bladeTrace());
        assertFalse(cue(CombatEffect.Style.BOSS, new AttackZone(AttackZone.Shape.LANE, 6, 1)).bladeTrace());
    }

    @Test void seededGougeAndBothLipsStayInsideTheAnnouncedSector() {
        for (double radius : new double[]{1, 3.5, 6, 12, 32}) {
            var zone = new AttackZone(AttackZone.Shape.CONE, radius, CONE.width());
            for (int seed = 0; seed < 64; seed++) {
                var edge = new CleaveTrace(zone, seed).edge();
                assertEquals(edge, new CleaveTrace(zone, seed).edge());
                assertNotEquals(edge, new CleaveTrace(zone, seed + 1).edge());
                assertEquals(0, edge.get(0).half());
                assertEquals(0, edge.get(edge.size() - 1).half());
                for (var point : edge) {
                    assertTrue(point.half() >= 0);
                    assertTrue(zone.distance(point.side(), point.along()) + 2.45 * point.half() <= 0);
                }
                assertTrue(edge.get(edge.size() - 1).side() < -.88 * radius);
            }
        }
    }

    @Test void floorBreaksInSwingOrderAndNeverOvertakesTheBlade() {
        var edge = new CleaveTrace(CONE, 35).edge();
        double last = 0;
        for (var point : edge) {
            assertTrue(point.tick() > last && point.tick() < 2);
            double share = SweepBlade.arc(point.tick() + SweepBlade.LEAD);
            assertEquals(CONE.width() * 1.06 * (1 - 2 * share), Math.atan2(point.side(), point.along()), 1e-6);
            last = point.tick();
        }
    }

    @Test void eachBreakOpensOnlyOnceEvenWhenSkippingFrames() {
        var edge = new CleaveTrace(CONE, 48).edge();
        for (int i = 1; i < edge.size(); i++) {
            var a = edge.get(i - 1);
            var b = edge.get(i);
            float last = 0;
            for (int step = 0; step < 400; step++) {
                float age = step / 100F;
                float visible = CleaveTrace.exposed(a, b, age);
                assertTrue(visible >= last && visible <= 1);
                if (age <= a.tick()) { assertEquals(0, visible); }
                if (age >= b.tick()) { assertEquals(1, visible); }
                last = visible;
            }
        }
    }
}
