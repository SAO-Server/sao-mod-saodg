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
        var pose = new PoseStack();
        CounterStroke.sample(t).apply(pose, side);
        return pose.last().pose().translate(1.13F * side / 16, .2F, 1.13F / 16)
                .rotateY((float) (-Math.PI / 2)).rotateZ((float) Math.toRadians(25))
                .scale(.68F).transformPosition(new Vector3f(-.3125F, -.3125F, 0));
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
            var first = CounterStroke.pickup(0, 1, equip);
            assertEquals(-.52F - .6F * Math.min(equip, .4F), first.y(), 1E-6F);
            var previous = first;
            for (int i = 1; i <= 120 * CounterStroke.END; i++) {
                float t = i / 120F;
                var direct = CounterStroke.sample(t);
                assertEquals(direct, CounterStroke.pickup(t, 0, equip));
                var delayed = CounterStroke.pickup(t, 1, equip);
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
}
