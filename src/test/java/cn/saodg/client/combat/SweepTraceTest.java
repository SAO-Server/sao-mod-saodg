package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class SweepTraceTest {
    private static final AttackZone CONE = new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50));

    private static CombatEffect effect(CombatEffect.Style style) {
        return new CombatEffect(CombatEffect.Kind.IMPACT, style, 5, 2, Vec3.ZERO, 0, 1, CONE, 0, 0);
    }

    @Test void threeTaperedGroovesOpenInBladeOrderInsideTheCone() {
        for (int seed = 0; seed < 30; seed++) {
            int lines = 0;
            double last = 0;
            for (var arc : SweepTrace.grooves(CONE, seed)) {
                if (arc.width() == 0) { lines++; last = 0; }
                assertTrue(arc.from() > last && arc.from() <= 1);
                assertTrue(Math.atan2(arc.side(), arc.along()) > Math.atan2(arc.toSide(), arc.toAlong()));
                assertTrue(CONE.distance(arc.toSide(), arc.toAlong()) + 3 * arc.toWidth() <= 0);
                last = arc.from();
            }
            assertEquals(3, lines);
        }
    }

    @Test void gapsStayFixedAsShallowCutsFillFirst() {
        for (int seed = 0; seed < 50; seed++) {
            var cuts = SweepTrace.grooves(CONE, seed);
            assertEquals(cuts, SweepTrace.grooves(CONE, seed));
            int gaps = 0;
            var previous = cuts.get(0);
            float deepest = 0;
            for (var cut : cuts) {
                if (cut.width() != 0 && cut.side() != previous.toSide()) { gaps++; }
                assertEquals(1, SweepTrace.residue(cut, 2.5F));
                float atSix = SweepTrace.residue(cut, 6);
                if (Math.hypot(cut.side(), cut.along()) < CONE.extent() * .55) { assertTrue(atSix < .45F); }
                deepest = Math.max(deepest, atSix);
                assertTrue(SweepTrace.residue(cut, 10) <= atSix);
                assertEquals(0, SweepTrace.residue(cut, 16));
                previous = cut;
            }
            assertEquals(3, gaps);
            assertTrue(deepest > .65F);
        }
    }

    @Test void onlyTheSweepUsesTheShortSidewaysRecoil() {
        var sweep = effect(CombatEffect.Style.HEAVY);
        var cleave = effect(CombatEffect.Style.BOSS);
        assertTrue(new CombatCue(sweep, null, 0).swept());
        assertFalse(new CombatCue(cleave, null, 0).swept());
        assertFalse(new CombatCue(sweep.as(CombatEffect.Kind.WINDUP, 30), null, 0).swept());
        assertFalse(new CombatCue(sweep.as(CombatEffect.Kind.BLOCK, 0), null, 0).swept());
        var fast = Recoil.of(sweep, 0, 2, 180, 1, 3);
        var slow = Recoil.of(cleave, 0, 2, 180, 1, 3);
        assertTrue(fast.yaw() > 4 * fast.pitch());
        assertTrue(fast.motion(1) > .99);
        assertEquals(0, fast.motion(7.5F));
        assertEquals(Recoil.swing(7.5F), slow.motion(7.5F));
        assertEquals(0, Recoil.of(sweep, 0, 2, 180, 0, 3).size());
    }

    @Test void joinOnlyTheExposedHalfSteps() {
        var steps = new ArrayList<GroundPatches.Step>();
        var top = new GroundPatches.Patch(0, 0, 1, 1, 1);
        GroundPatches.join(steps, top, (x, z) -> {
            if (x < 0) { return z < .5 ? .5 : 1; }
            if (x > 1) { return Double.NEGATIVE_INFINITY; }
            if (z > 1) { return -.5; }
            return z < 0 ? 0 : 1;
        });
        assertEquals(3, steps.size());
        var half = steps.stream().filter(step -> step.dx() == -1).findFirst().orElseThrow();
        assertEquals(.5, half.to());
        assertEquals(.5, half.bottom());
        assertTrue(half.x(0) < 0);
        assertEquals(.5, half.z(.5F));
        assertEquals(2, steps.stream().filter(step -> step.dz() == -1).count());
        steps.clear();
        GroundPatches.join(steps, top, (x, z) -> x >= 0 && z >= 0 && x < 1 && z < 1 ? 1.5 : .5);
        assertTrue(steps.isEmpty());
    }
}
