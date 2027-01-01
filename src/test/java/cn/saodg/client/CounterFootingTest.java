package cn.saodg.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static java.lang.Math.*;

class CounterFootingTest {
    private static void grounded(AttackPose p, boolean right) {
        var foot = CounterFooting.leg(p, right);
        var stance = p.stance();
        double c = cos(p.lean()), s = sin(p.lean()), z = foot.roll(), a = foot.pitch();
        double offset = 12 * (1 - stance.weight());
        double hip = 12 - stance.drop() - offset * (1 - c);
        double length = 12 * foot.length();
        double across = -sin(z) * cos(a) * length;
        double down = cos(z) * cos(a) * length;
        double back = sin(a) * length;
        double lowest = down * c - back * s + 2 * (abs(c * sin(z)) + abs(c * cos(z) * sin(a) + s * cos(a)));
        assertEquals(right ? stance.lift() : 0, hip - lowest, .002);
        assertEquals(right ? -stance.spread() : 0, across + stance.across(), .002);
        assertEquals(right ? stance.step() - 1.75 * (1 - stance.weight()) : .5, stance.forward() + offset * s - down * s - back * c, .002);
        assertTrue(foot.length() > .55 && foot.length() < 1.18);
    }

    @Test void leftSoleDoesNotSlideOrFloatWhileTheOtherBootTakesTheStep() {
        var open = AttackPose.of(AttackPose.Kind.CLEAVE, AttackPose.Move.RECOVER, 0, 1, 0);
        for (int hand : new int[]{-1,1}) {
            for (int i = -120; i <= 1500; i++) {
                float age = i / 60F;
                for (boolean right : new boolean[]{false,true}) {
                    grounded(open.drivenBack(age, hand), right);
                    grounded(open.counter(age, hand), right);
                }
            }
        }
    }

    @Test void theIncomingContactDoesNotPoseAStationaryEnemyAsRunning() {
        for (var kind : new AttackPose.Kind[]{AttackPose.Kind.SWEEP, AttackPose.Kind.CLEAVE}) {
            var open = AttackPose.of(kind, AttackPose.Move.RECOVER, 0, 1, 0);
            for (boolean right : new boolean[]{false,true}) {
                var boot = CounterFooting.leg(open,right);
                float prior = (open.lean() * .35F + (right ? open.stride() : -open.stride())) * open.amount();
                assertEquals(prior, boot.pitch(), .012);
                grounded(open, right);
                assertEquals(0, boot.roll(), 1e-5);
                assertTrue(boot.length() > .92 && boot.length() <= 1.001);
            }
        }
    }

    @Test void vanillaDamageCanReachARunBeforeTheConfirmedCounterBegins() {
        var walk = new net.minecraft.world.entity.WalkAnimationState();
        walk.setSpeed(1.5F);
        float previous = 0;
        for (int frame = 0; frame < 3; frame++) {
            float sub = frame / 3F;
            float stride = min(1, walk.speed(sub));
            assertEquals(frame * .5F, stride, .0001);
            float vanilla = (float) cos(walk.position(sub) * .6662F) * 1.4F * stride;
            float carry = CounterFooting.support(sub - 2, AttackPose.DRIVE_TICKS, 0, 0, 0);
            assertEquals(1F, carry);
            var open = AttackPose.of(AttackPose.Kind.CLEAVE, AttackPose.Move.RECOVER, 0, 1, 0);
            float held = vanilla + carry * (CounterFooting.leg(open, true).pitch() - vanilla);
            if (frame > 0) { assertEquals(previous, held, .0001); }
            if (frame == 2) { assertTrue(vanilla > 1.25F && held < .18F); }
            previous = held;
        }
        // Presentation never writes back into the real gait state.
        assertEquals(1.5F, walk.speed());
    }

    @Test void genuineTravelAndTheEndOfTheCounterReleaseTheCorrection() {
        for (float duration : new float[]{AttackPose.DRIVE_TICKS, AttackPose.COUNTER_TICKS}) {
            assertEquals(1,CounterFooting.support(-2, duration, 0, 0, 0));
            assertEquals(1,CounterFooting.support(5, duration, .01, 0, 0));
            assertEquals(0,CounterFooting.support(0, duration, .12, 0, 0));
            assertEquals(0,CounterFooting.support(-1, duration, 0, -.12, 0));
            assertEquals(0,CounterFooting.support(1, duration, 0, 0, .12));
            assertEquals(.5,CounterFooting.support(0,duration,0,.06,0),1e-5);
            assertEquals(.5,CounterFooting.support(duration-1.5F,duration,0,0,0),1e-5);
            assertEquals(0,CounterFooting.support(duration,duration,0,0,0));
        }
    }
}
