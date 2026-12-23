package cn.saodg.client.combat;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlastMotionTest {
    private static BlastDust cloud() { return new BlastDust(Vec3.ZERO, new Vec3(.5, .02, 0), 0, 1, .9F, 100, 40, 3, new Vector3f(1, 1, 1), 0); }

    @Test void dustIsThrownHardAndBrakesButNeverStops() {
        var puff = cloud(); double first = puff.position(4).x - puff.position(0).x, later = puff.position(24).x - puff.position(20).x;
        assertTrue(first > 1.2, "A blow has to push dust more than a block in the first ticks"); assertTrue(later > 0 && later < first / 8);
        for (int age = 1; age < 40; age++) { assertTrue(puff.position(age).x > puff.position(age - 1).x); assertTrue(puff.radius(age) > puff.radius(age - 1)); }
    }
    @Test void dustArrivesAtOnceAndThinsWithoutAJump() {
        var puff = cloud(); assertEquals(0, puff.left(0)); assertTrue(puff.left(2) > .8F);
        for (float age = 2; age < 40; age += .5F) { assertTrue(puff.left(age + .5F) < puff.left(age)); assertTrue(puff.left(age) - puff.left(age + .5F) < .05F); }
        assertEquals(0, puff.left(40)); assertFalse(puff.over(139)); assertTrue(puff.over(140));
    }
    @Test void dustNeverCoversTheEyes() { assertEquals(0, BlastDust.veil(.5)); assertTrue(BlastDust.veil(2) < .35F); assertEquals(1, BlastDust.veil(6)); }
    @Test void dustIsDarkInTheDarkAndNeverBlack() {
        assertEquals(.18F, BlastDust.brightness(0, 0, 1), 1.0E-6); assertEquals(1, BlastDust.brightness(0, 15, 1), 1.0E-6); assertTrue(BlastDust.brightness(0, 15, .2F) < .4F); assertEquals(1, BlastDust.brightness(15, 0, 0), 1.0E-6);
    }
    @Test void sparksRiseFallAndStayAboveTheFloor() {
        var up = new Vec3(.1, .6, 0); double top = 0; Vec3 last = Vec3.ZERO;
        for (int age = 0; age < 40; age++) {
            var at = BlastLight.flight(new Vec3(0, .5, 0), up, .05, age, .1); assertTrue(at.y >= .1); assertTrue(age == 0 || at.x > last.x); top = Math.max(top, at.y); last = at;
        }
        assertTrue(top > 1.5); assertTrue(last.y < .2, "A spark that has landed must not float back up");
    }
}
