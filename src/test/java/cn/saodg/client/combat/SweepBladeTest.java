package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SweepBladeTest {
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);

    @Test void sweepDrawsThroughoutTheWarningAndMeetsTheSameImpactArc() {
        double last = 0;
        for (int frame = 18; frame <= 78; frame++) {
            double draw = SweepBlade.sweepDraw(frame / 90D, (frame - 90) / 3D);
            assertTrue(draw > last);
            last = draw;
        }
        assertTrue(last > 1.6);
        assertEquals(1, SweepBlade.sweepDraw(1, 0));
        assertEquals(1, SweepBlade.sweepDraw(1, 2));
    }

    @Test void sweepPointRisesAfterTheWristAndLevelsBeforeTheTurn() {
        assertEquals(0, SweepBlade.sweepLift(.58, -12));
        assertEquals(.16, SweepBlade.sweepLift(.76, -7.2), 1e-6);
        for (int length = 1; length <= 40; length++) {
            double last = 0;
            for (int i = 0; i <= length * 60; i++) {
                double tick = i / 60D - length;
                double progress = i / (60D * length);
                double lift = SweepBlade.sweepLift(progress, tick);
                assertTrue(lift >= 0 && lift <= .16);
                assertTrue(Math.abs(lift - last) < .006);
                if (tick >= -2.2 || progress >= .90) { assertEquals(0, lift); }
                last = lift;
            }
        }
    }

    @Test void cleaveRidesOverAStepWithoutClimbingWallsOrLiftingTheNearWave() {
        var zone = new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35));
        var impact = new CombatEffect(CombatEffect.Kind.IMPACT, CombatEffect.Style.BOSS, 2, 1,
                Vec3.ZERO, 0, 1, zone, 0, 0);
        var cue = new CombatCue(impact, null, 0);
        var inside = new Vec3(0, 1.62, 4);
        var outside = new Vec3(5, 3, 7);
        double tick = 1.3 - SweepBlade.LEAD;
        var near = SweepBlade.front(cue, inside, tick);
        var far = SweepBlade.front(cue, outside, tick);
        cue.paving = SweepBlade.Paving.trace(impact, (x, z) -> x >= 3 && z >= 2 ? 1 : 0);
        assertTrue(cue.paving.contact() > .65 && cue.paving.contact() < .80);
        assertEquals(near, SweepBlade.front(cue, inside, tick));
        assertTrue(SweepBlade.front(cue, outside, tick).y > far.y + .7);
        assertEquals(0, cue.paving.lift(.5));
        for (int i = 1; i <= 1000; i++) {
            assertTrue(Math.abs(cue.paving.lift(i / 1000D) - cue.paving.lift((i - 1) / 1000D)) < .025);
        }
        for (double height : new double[] {-1, 0, 2}) {
            var level = SweepBlade.Paving.trace(impact, (x, z) -> height);
            assertEquals(-1, level.contact());
            assertEquals(0, level.lift(.9));
        }
    }

    @Test void aClippedShoulderDoesNotSuppressTheFloorWarning() {
        var from = new Vec3(0, -1.62, 2.4);
        var left = new Vec3(1, 0, 0);
        var up = new Vec3(0, 1, 0);
        assertEquals(1, GuardTell.inFrame(from, FORWARD, left, up, .81, 1.43));
        assertEquals(0, GuardTell.inFrame(from, FORWARD.scale(-1), left.scale(-1), up, .81, 1.43));
        assertEquals(0, GuardTell.inFrame(from, FORWARD, left, up, 3, 5));
        assertEquals(0, GuardTell.inFrame(from, left, FORWARD.scale(-1), up, .81, 1.43));
    }

    @Test void obliqueGuardRemainsAboveTheHotbarAndOutsideTheHeldSword() {
        var left = new Vec3(1, 0, 0);
        var up = new Vec3(0, 1, 0);
        for (double x : new double[]{-1.96, 1.96}) {
            var from = new Vec3(x, -1.62, 2);
            var at = GuardTell.framed(from, FORWARD, left, up, .81, 1.43);
            assertNotNull(at);
            assertTrue(Math.abs(at.x) * .81 <= .541 * at.z);
            assertTrue(at.y * 1.43 >= -.441 * at.z);
            assertEquals(1, GuardTell.framedShare(from, FORWARD, left, up, .81, 1.43));
            assertEquals(0, GuardTell.framedShare(from, FORWARD.scale(-1), left, up, .81, 1.43));
        }
    }

    @Test void drawsBackBeforeImpactAndTravelsWithTheCrescent() {
        assertEquals(0, SweepBlade.turn(-4));
        assertEquals(.12, SweepBlade.turn(0), 1e-6);
        assertEquals(0, SweepBlade.arc(0));
        assertEquals(1, SweepBlade.arc(2.6));
        assertEquals(1, SweepBlade.turn(4));
        for (int step = -22; step < 26; step++) {
            assertTrue(SweepBlade.turn(step / 10D) < SweepBlade.turn((step + 1) / 10D));
        }
    }

    @Test void theSweepTurnsThroughTheLastWarningTickWithoutLeadingTheCrescentAcrossCenter() {
        double last = 0;
        for (int frame = -2; frame <= 0; frame++) {
            double share = SweepBlade.arc(SweepBlade.aim(frame / 3D, false) + SweepBlade.LEAD);
            assertTrue(share > last && share < .5);
            last = share;
        }
        assertEquals(1D / 3, SweepBlade.aim(1D / 3, false));
        assertEquals(1, SweepBlade.aim(1, false));
        assertEquals(-2, SweepBlade.aim(-2, false));
    }

    @Test void pointNeverTravelsThroughTheCamera() {
        assertEquals(0, SweepBlade.reach(Vec3.ZERO, FORWARD, 2));
        for (double far = .8; far < 4; far += .05) {
            Vec3 grip = new Vec3(0, 0, -far);
            double length = SweepBlade.reach(grip, FORWARD, 2.22);
            assertTrue(length >= 0 && length <= 2.22);
            assertTrue(grip.add(FORWARD.scale(length)).length() >= .7799);
        }
    }

    @Test void defenderSeesTheNearWaveWhileBystanderSeesTheFullCone() {
        var zone = new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35));
        var impact = new CombatEffect(CombatEffect.Kind.IMPACT, CombatEffect.Style.BOSS, 2, 1,
                Vec3.ZERO, 0, 1, zone, 0, 0);
        var cue = new CombatCue(impact, null, 0);
        var inside = new Vec3(0, 1.62, 4);
        var outside = new Vec3(5, 3, 7);
        var near = SweepBlade.front(cue, inside, -SweepBlade.LEAD).add(inside);
        var far = SweepBlade.front(cue, outside, -SweepBlade.LEAD).add(outside);
        assertEquals((4 - .95) * .93, near.horizontalDistance(), 1e-6);
        assertEquals(6 * .93, far.horizontalDistance(), 1e-6);
        assertEquals(1.42 + 1.77 / 2 + .63, near.y, 1e-6);
        assertEquals(1.55 + 1.73 / 2 + .63, far.y, 1e-6);
        assertTrue(near.x < 0 && far.x < 0);
        assertTrue(SweepBlade.front(cue, inside, 0).x < 0);
        assertTrue(SweepBlade.front(cue, inside, 1D / 3).x > 0);
        assertEquals(1, GuardTell.visibility(impact, inside, 0));
        assertEquals(0, GuardTell.visibility(impact, outside, 0));
        assertEquals(0, GuardTell.visibility(impact, inside, 55));
        assertEquals(0, GuardTell.visibility(impact, new Vec3(0, 1.62, -2), 0));
        var end = SweepBlade.front(cue, inside, 3.2).add(inside);
        assertTrue(end.x > 0 && end.y < near.y);
        assertEquals((4 - .95) * .98, end.horizontalDistance(), 1e-6);
    }

    @Test void fullLengthAwayFromTheEyesAndSmoothlyShorterOnApproach() {
        assertEquals(2, SweepBlade.reach(new Vec3(0, 0, 1), FORWARD, 2));
        assertEquals(2, SweepBlade.reach(new Vec3(2, 0, -1), FORWARD, 2));
        double last = 0;
        for (int step = 0; step <= 150; step++) {
            double length = SweepBlade.reach(new Vec3(step / 100D, 0, -1.4), FORWARD, 2);
            assertTrue(length >= last);
            if (step > 0) { assertTrue(length - last < .04); }
            last = length;
        }
    }
}
