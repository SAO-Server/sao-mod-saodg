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
    @Test void aSwingPassesInFrontOfWhoeverItHits() {
        var sweep = new cn.saodg.domain.encounter.AttackZone(cn.saodg.domain.encounter.AttackZone.Shape.CONE, 3.5, .87);
        for (double far = 1.4; far < 3.5; far += .1) { double at = BlastLight.passing(sweep, 0, far); assertTrue(at > 0 && at < far - .3, "Between the attacker and the eyes at " + far); }
        assertEquals(0, BlastLight.passing(sweep, 0, 6)); assertEquals(0, BlastLight.passing(sweep, 0, -3), "Behind the attacker"); assertEquals(0, BlastLight.passing(sweep, 3, .5), "Beside it");
    }
    @Test void dustNeverCoversTheEyes() { assertEquals(0, BlastDust.veil(.5)); assertTrue(BlastDust.veil(2) < .35F); assertEquals(1, BlastDust.veil(6)); }
    @Test void dustIsDarkInTheDarkAndNeverBlack() {
        assertEquals(.04F, BlastDust.brightness(0, 0, 1, 0), 1.0E-6); assertEquals(1, BlastDust.brightness(0, 15, 1, 0), 1.0E-6); assertTrue(BlastDust.brightness(0, 15, .2F, 0) < .3F); assertEquals(1, BlastDust.brightness(15, 0, 0, 0), 1.0E-6);
        float last = 0; for (int level = 0; level < 16; level++) { float lit = BlastDust.brightness(level, 0, 0, 0); assertTrue(lit >= last && BlastDust.brightness(level, 0, 0, 1) >= lit, "The brightness setting lifts dust as it lifts the floor"); last = lit; }
    }
    @Test void dustReflectsTheFlashButNeverGlows() {
        var grey = new Vector3f(.8F, .75F, .7F);
        for (float light = 0; light <= 1; light += .1F) { for (float glow = 0; glow <= 1; glow += .1F) { var shown = BlastDust.shade(grey, light, glow); assertTrue(shown.x <= grey.x && shown.y <= grey.y && shown.z <= grey.z); if (light < .5F) { assertTrue(shown.x <= .5F * grey.x + 1.0E-6F, "Below what the glow picks up"); } } }
        assertTrue(BlastDust.shade(grey, .2F, 1).x > BlastDust.shade(grey, .2F, 0).x);
    }
    @Test void sparksRiseFallAndStayAboveTheFloor() {
        var up = new Vec3(.1, .6, 0); double top = 0; Vec3 last = Vec3.ZERO;
        for (int age = 0; age < 40; age++) {
            var at = BlastLight.flight(new Vec3(0, .5, 0), up, .05, age, .1); assertTrue(at.y >= .1); assertTrue(age == 0 || at.x > last.x); top = Math.max(top, at.y); last = at;
        }
        assertTrue(top > 1.5); assertTrue(last.y < .2, "A spark that has landed must not float back up");
    }
    /** The game moves a particle by its speed first and then takes off weight and two hundredths of drag. */
    @Test void stonesAreBackOnTheFloorElevenTicksAfterTheBlow() {
        for (double up : new double[] {.18, .40, .52, .53}) { double y = 0, speed = up; int ticks = 0; do { speed -= .04 * BlastChunk.WEIGHT; y += speed; speed *= .98; ticks++; } while (y > 0); assertTrue(ticks <= 11, up + " took " + ticks); }
    }
    @Test void aLungeArrivesWithinTwoTicksAndGoesAllTheWayBack() {
        assertEquals(0, LungeDash.out(0)); assertTrue(LungeDash.out(1) < .5, "It leaves slower than it arrives"); assertEquals(1, LungeDash.out(LungeDash.OUT)); assertEquals(1, LungeDash.out(9));
        double last = 0; for (int age = 0; age <= LungeDash.BACK; age++) { double back = LungeDash.back(age); assertTrue(back >= last); last = back; } assertEquals(1, last);
    }
    @Test void aPieceKnockedOffARockLeavesItClosed() {
        var corners = new Vector3f[8]; for (int i = 0; i < 8; i++) { corners[i] = new Vector3f((i & 1) * 2 - 1, (i & 2) - 1, (i & 4) / 2F - 1).mul(.8F + .02F * i); }
        java.util.List<Vector3f[]> solid = new java.util.ArrayList<>(); for (var face : new int[][] {{2, 6, 7, 3}, {0, 1, 5, 4}, {4, 5, 7, 6}, {1, 0, 2, 3}, {5, 1, 3, 7}, {0, 4, 6, 2}}) { solid.add(new Vector3f[] {corners[face[0]], corners[face[1]], corners[face[2]], corners[face[3]]}); }
        for (int corner : new int[] {7, 0, 5}) {
            var way = new Vector3f(corners[corner]).normalize(); var left = BlastChunk.chipped(solid, way, way.dot(corners[corner]) * .7F); assertEquals(solid.size() + 1, left.size()); assertTrue(BlastChunk.normal(left.get(left.size() - 1)).dot(way) > 0, "The new side looks outwards");
            var sum = new Vector3f(); for (var side : left) { if (side.length > 2) { sum.add(BlastChunk.normal(side)); } } assertEquals(0, sum.length(), 1.0E-4, "All sides together close it"); solid = left;
        }
        assertSame(solid, BlastChunk.chipped(solid, new Vector3f(0, 1, 0), 9), "A plane that misses it changes nothing");
    }
}
