package cn.saodg.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.saodg.client.AttackPose.Kind.CLEAVE;
import static cn.saodg.client.AttackPose.Kind.SWEEP;
import static cn.saodg.client.AttackPose.Move.STRIKE;
import static cn.saodg.client.AttackPose.Move.WINDUP;
import static org.junit.jupiter.api.Assertions.*;

class ShoulderLeadTest {
    private static final List<AttackPose.Kind> CUTS = List.of(SWEEP, CLEAVE);

    @Test void otherMovesAndMissingWarningsKeepTheirOriginalPose() {
        for (var kind : AttackPose.Kind.values()) {
            assertEquals(0, AttackPose.lead(kind, -1));
            assertEquals(0, AttackPose.lead(kind, .73F));
            if (!CUTS.contains(kind)) { assertEquals(0, AttackPose.lead(kind, 1)); }
            for (var move : AttackPose.Move.values()) {
                for (float t : new float[]{0, .25F, 1.2F, 4, 6, 18, 31}) {
                    var before = AttackPose.of(kind, move, t, .93F, t);
                    assertEquals(before, AttackPose.onCue(kind, move, t, .93F, t, 0));
                    if (!CUTS.contains(kind) || move != WINDUP && move != STRIKE) {
                        assertEquals(before, AttackPose.onCue(kind, move, t, .93F, t, .31F));
                    }
                }
            }
        }
    }

    @Test void aHeldWarningCanOnlyStartTheTurn() {
        for (var kind : CUTS) {
            var loaded = AttackPose.of(kind, WINDUP, 30, 1, 30);
            float max = AttackPose.lead(kind, 1);
            var ready = AttackPose.onCue(kind, WINDUP, 30, 1, 30, max);
            var release = AttackPose.onCue(kind, STRIKE, 0, 1, 30, max);
            assertEquals(max, AttackPose.lead(kind, 2));
            assertEquals(release.twist(), ready.twist(), 1e-5);
            assertEquals(release.rightX(), ready.rightX(), 1e-5);
            assertEquals(release.stance().step(), ready.stance().step(), 1e-5);
            assertTrue(ready.twist() > .62F && ready.twist() < loaded.twist() - .32F);
            assertTrue(ready.rightY() > .29F);
            assertTrue(ready.stance().step() < 0);
            assertTrue(ready.stance().lift() > 1);
            assertEquals(ready, AttackPose.onCue(kind, WINDUP, 47, 1, 47, max));
        }
    }

    @Test void weightMovesBeforeTheWristAndBothSettleAtTheOriginalCrossing() {
        for (var kind : CUTS) {
            float contact = AttackPose.swing(kind);
            var loaded = AttackPose.of(kind, STRIKE, 0, 1, 0);
            var landed = AttackPose.of(kind, STRIKE, contact, 1, 0);
            float max = AttackPose.lead(kind, 1);
            for (int k = 0; k <= 20; k++) {
                float lead = max * k / 20;
                float previous = loaded.twist();
                for (int i = 0; i < 100; i++) {
                    var p = AttackPose.onCue(kind, STRIKE, contact * i / 100, 1, 0, lead);
                    assertTrue(p.twist() <= previous + 1e-5);
                    assertTrue(p.twist() >= landed.twist() - 1e-5);
                    previous = p.twist();
                    float turned = (p.twist() - loaded.twist()) / (landed.twist() - loaded.twist());
                    float wrist = (p.rightY() - loaded.rightY()) / (landed.rightY() - loaded.rightY());
                    assertTrue(turned + 1e-5F >= wrist);
                    if (i >= 75) {
                        assertEquals(0, p.stance().lift(), 1e-5);
                        assertEquals(landed.stance().step(), p.stance().step(), 1e-5);
                    }
                }
                for (float after : new float[]{0, .3F, 1.25F, 2, 4, 6, 8, 12, 22}) {
                    float t = contact + after;
                    assertEquals(AttackPose.of(kind, STRIKE, t, 1, 0), AttackPose.onCue(kind, STRIKE, t, 1, 0, lead));
                }
            }
        }
    }

    @Test void eachStepAndTurnIsSmallerInTheThirtyTickExchange() {
        for (var kind : CUTS) {
            float contact = AttackPose.swing(kind);
            float max = AttackPose.lead(kind, 1);
            double turn = 0, step = 0, previousTurn = 0, previousStep = 0;
            for (int f = 1; f <= 12; f++) {
                float age = f / 3F;
                var last = AttackPose.onCue(kind, STRIKE, age - 1 / 3F, 1, age, max);
                var next = AttackPose.onCue(kind, STRIKE, age, 1, age, max);
                var a = AttackPose.of(kind, STRIKE, age - 1 / 3F, 1, age);
                var b = AttackPose.of(kind, STRIKE, age, 1, age);
                turn = Math.max(turn, Math.abs(last.twist() - next.twist()));
                step = Math.max(step, Math.abs(last.stance().step() - next.stance().step()));
                previousTurn = Math.max(previousTurn, Math.abs(a.twist() - b.twist()));
                previousStep = Math.max(previousStep, Math.abs(a.stance().step() - b.stance().step()));
            }
            assertTrue(turn < .8 * previousTurn);
            assertTrue(step < .8 * previousStep);
            assertEquals(AttackPose.of(kind, STRIKE, contact, 1, 0), AttackPose.onCue(kind, STRIKE, contact, 1, 0, max));
        }
    }
}
