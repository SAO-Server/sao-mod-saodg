package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CounterStrokeTest {
    @Test void cutsInwardThroughTheConfirmedBeatAndThenRecoversLow() {
        var rest = CounterStroke.sample(0);
        var contact = CounterStroke.sample(CounterStroke.CONTACT);
        var follow = CounterStroke.sample(3.9F);
        var returnArc = CounterStroke.sample(6);
        assertTrue(rest.x() > contact.x() && contact.x() > follow.x());
        assertTrue(follow.x() < returnArc.x() && returnArc.x() < rest.x());
        assertTrue(rest.pitch() > contact.pitch() && contact.pitch() > follow.pitch());
        assertTrue(returnArc.pitch() < contact.pitch());
        assertTrue(returnArc.y() < contact.y());
        assertEquals(rest, CounterStroke.sample(CounterStroke.END));
        assertEquals(rest, CounterStroke.sample(-.1F));
        assertEquals(rest, CounterStroke.sample(CounterStroke.END + .1F));
    }

    @Test void noSuddenChangesAtContactBrakingOrRejoiningTheHeldModel() {
        var last = CounterStroke.sample(0);
        for (int i = 1; i <= 120 * CounterStroke.END; i++) {
            var pose = CounterStroke.sample(i / 120F);
            assertTrue(Math.abs(last.x() - pose.x()) < .004);
            assertTrue(Math.abs(last.y() - pose.y()) < .004);
            assertTrue(Math.abs(last.z() - pose.z()) < .004);
            assertTrue(Math.abs(last.yaw() - pose.yaw()) < .5);
            assertTrue(Math.abs(last.roll() - pose.roll()) < .25);
            assertTrue(Math.abs(last.pitch() - pose.pitch()) < .6);
            last = pose;
        }
    }

    // Same first-person display transform as minecraft:item/handheld, with
    // ItemTransform.apply's left-hand translation and signed rotations.
    private static Vector3f grip(float t, int side) {
        return point(CounterStroke.sample(t), side, -.3125F);
    }

    private static Vector3f point(CounterStroke.Pose hand, int side, float pixel) {
        var pose = new PoseStack();
        hand.apply(pose, side);
        return pose.last().pose().translate(1.13F * side / 16, .2F, 1.13F / 16)
                .rotateY((float) (-Math.PI / 2)).rotateZ((float) Math.toRadians(25))
                .scale(.68F).transformPosition(new Vector3f(pixel, pixel, 0));
    }

    @Test void bothHandsMirrorTheLeatherGripAndReturnBelowTheFrame() {
        Vector3f previous = grip(0, 1);
        for (int i = 0; i <= 120 * CounterStroke.END; i++) {
            float time = i / 120F;
            Vector3f right = grip(time, 1);
            Vector3f left = grip(time, -1);
            assertEquals(-right.x, left.x, 1E-5F);
            assertEquals(right.y, left.y, 1E-5F);
            assertEquals(right.z, left.z, 1E-5F);
            assertTrue(right.distance(previous) < .005F);
            assertTrue(right.z < -.5F);
            previous = right;
        }
        assertEquals(grip(0, 1), previous);
        assertTrue(previous.y < previous.z * Math.tan(Math.toRadians(35)));
    }

    @Test void lateContactPicksUpOnlyTheCurrentDipAndMeetsTheSameEdge() {
        for (float equip : new float[]{0, .1F, .25F, .4F, 1}) {
            var first = CounterStroke.pickup(0, 1, equip, false);
            assertEquals(-.52F - .6F * Math.min(equip, .4F), first.y(), 1E-6F);
            var previous = first;
            for (int i = 1; i <= 120 * CounterStroke.END; i++) {
                float t = i / 120F;
                var direct = CounterStroke.sample(t);
                assertEquals(direct, CounterStroke.pickup(t, 0, equip, false));
                var delayed = CounterStroke.pickup(t, 1, equip, false);
                assertEquals(direct.x(), delayed.x());
                assertEquals(direct.z(), delayed.z());
                assertEquals(direct.pitch(), delayed.pitch());
                assertEquals(direct.yaw(), delayed.yaw());
                assertEquals(direct.roll(), delayed.roll());
                assertTrue(delayed.y() <= direct.y());
                assertTrue(Math.abs(previous.y() - delayed.y()) < .005F);
                if (t >= 1.45F) { assertEquals(direct, delayed); }
                previous = delayed;
            }
        }
    }

    @Test void cleaveSinksFartherThanASweepAndReducedMotionKeepsTheBeat() {
        var rest = CounterStroke.sample(0);
        assertEquals(rest, CounterStroke.received(0, true, 1));
        assertEquals(rest, CounterStroke.received(-1, false, 1));
        assertEquals(rest, CounterStroke.received(CounterStroke.END, true, 1));
        var dip = CounterStroke.received(2.85F, true, 1);
        var sweep = CounterStroke.received(1.83F, false, 1);
        var quiet = CounterStroke.received(2.85F, true, 0);
        assertTrue(dip.pitch() < sweep.pitch() && sweep.pitch() < 0);
        assertTrue(dip.y() < sweep.y());
        assertTrue(dip.pitch() < quiet.pitch() && quiet.pitch() < rest.pitch());
        assertTrue(CounterStroke.received(7.25F, true, 1).y() > rest.y());
    }

    @Test void aReceivedHitDropsTheGripOutsideAndKeepsThePointUnderThePassingEdge() {
        for (int side : new int[]{-1, 1}) {
            var rest = point(CounterStroke.sample(0), side, -.3125F);
            for (boolean cleave : new boolean[]{false, true}) {
                for (float shake : new float[]{0, .5F, 1}) {
                    for (int i = 1; i <= 12; i++) {
                        var hand = CounterStroke.received(i / 3F, cleave, shake);
                        var grip = point(hand, side, -.3125F);
                        var tip = point(hand, side, .4375F);
                        assertTrue(grip.y < rest.y && grip.x * side > rest.x * side);
                        assertTrue(tip.x * side > .80F * -tip.z, "Keep the sword on its own side");
                        if (i >= (cleave ? 5 : 3)) {
                            assertTrue(tip.y < .30F * tip.z, "Pass below the striking edge");
                        }
                    }
                }
            }
        }
    }

    @Test void cleavePullsTheGripBackAndKeepsTheTipOffTheCounterattackLine() {
        for (int side : new int[]{1, -1}) {
            var idle = point(CounterStroke.sample(0), side, -.3125F);
            var caught = point(CounterStroke.received(1.65F, true, 1), side, -.3125F);
            var bent = point(CounterStroke.received(2.85F, true, 1), side, -.3125F);
            assertTrue(bent.z > caught.z && caught.z > idle.z);
            assertTrue(bent.y < caught.y - .04F);
            assertTrue(point(CounterStroke.drive(3.45F), side, -.3125F).z < idle.z);
            for (int i = 0; i <= 120 * CounterStroke.END; i++) {
                var hand = CounterStroke.received(i / 120F, true, 1);
                var tip = point(hand, side, .4375F);
                assertTrue(side * tip.x > .10F * -tip.z);
            }
        }
    }

    @Test void pointFirstDriveReachesFartherWhileStayingOnTheSwordSide() {
        var contact = CounterStroke.drive(CounterStroke.CONTACT);
        var reach = CounterStroke.drive(3.45F);
        assertTrue(contact.z() < CounterStroke.sample(CounterStroke.CONTACT).z());
        assertTrue(reach.z() < contact.z() && reach.x() > 0);
        assertTrue(CounterStroke.drive(7).x() > reach.x());
        assertEquals(contact, CounterStroke.pickup(CounterStroke.CONTACT, 1, .4F, true));
        assertEquals(CounterStroke.sample(0), CounterStroke.drive(CounterStroke.END));
    }

    @Test void incomingAndReturningWristStayContinuousThroughEveryHandoff() {
        for (int path = 0; path < 4; path++) {
            var previous = CounterStroke.sample(0);
            if (path == 3) { previous = CounterStroke.pickup(0, 1, .4F, true); }
            for (int i = 1; i <= 120 * CounterStroke.END; i++) {
                float age = i / 120F;
                var p = switch (path) {
                    case 0, 1 -> CounterStroke.received(age, path == 1, 1);
                    case 2 -> CounterStroke.drive(age);
                    default -> CounterStroke.pickup(age, 1, .4F, true);
                };
                assertTrue(Math.abs(p.x() - previous.x()) < .005F);
                assertTrue(Math.abs(p.y() - previous.y()) < .006F);
                assertTrue(Math.abs(p.z() - previous.z()) < .005F);
                assertTrue(Math.abs(p.yaw() - previous.yaw()) < .5F);
                assertTrue(Math.abs(p.pitch() - previous.pitch()) < .6F);
                assertTrue(Math.abs(p.roll() - previous.roll()) < .4F);
                previous = p;
            }
            assertEquals(CounterStroke.sample(0), previous);
        }
    }
}
