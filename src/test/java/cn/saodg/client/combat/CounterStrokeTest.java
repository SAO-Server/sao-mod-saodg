package cn.saodg.client.combat;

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
}
