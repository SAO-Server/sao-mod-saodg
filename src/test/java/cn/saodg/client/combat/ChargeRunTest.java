package cn.saodg.client.combat;

import cn.saodg.domain.encounter.SentinelCharge;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The drawn charge has to be where the server's is, or the damage arrives without a body. */
class ChargeRunTest {
    private static final int LENGTH = 12; private static final double EXTENT = 9;

    @Test void theBodyIsDrawnWhereTheServerPutsItEveryTick() {
        assertEquals(0, ChargeRun.way(EXTENT, 0, LENGTH), 1.0E-9); assertEquals(EXTENT, ChargeRun.way(EXTENT, LENGTH, LENGTH), 1.0E-9);
        for (int age = 1; age <= LENGTH; age++) { assertEquals(EXTENT * SentinelCharge.covered(age / (double) LENGTH), ChargeRun.way(EXTENT, age, LENGTH), 1.0E-9); assertTrue(ChargeRun.way(EXTENT, age, LENGTH) > ChargeRun.way(EXTENT, age - 1, LENGTH)); }
    }
    @Test void theShoulderArrivesAsTheHitIsDecidedAndNotBefore() {
        for (double along = .5; along <= EXTENT; along += .25) {
            double before = 0;
            for (int age = 1; age <= LENGTH && ChargeRun.way(EXTENT, age, LENGTH) <= along; age++) {
                double at = ChargeRun.towards(ChargeRun.way(EXTENT, age, LENGTH), along); assertTrue(at >= before && at <= Math.max(0, along - ChargeRun.GAP) + 1.0E-9, "Never closer than the gap"); before = at;
            }
            assertEquals(Math.max(0, along - ChargeRun.GAP), ChargeRun.towards(along, along), 1.0E-9, "There as the hit is decided");
        }
        double last = ChargeRun.towards(ChargeRun.way(EXTENT, 9, LENGTH), 6) - ChargeRun.towards(ChargeRun.way(EXTENT, 8, LENGTH), 6); assertTrue(last > .5, "It still comes on in the last tick: " + last); assertEquals(2, ChargeRun.HOLD);
    }
    @Test void theFaceFillsTheViewOnlyWhenTheBlowIsFelt() {
        // One tick before the word of the server the body still has most of a run to go.
        int hit = 10; double along = ChargeRun.way(EXTENT, hit, LENGTH), before = ChargeRun.towards(ChargeRun.way(EXTENT, hit - ChargeRun.WORD, LENGTH), along); assertTrue(along - ChargeRun.GAP - before > .5, "Left to go: " + (along - ChargeRun.GAP - before));
    }
    @Test void theViewIsTakenAlongAndGivenBack() {
        assertEquals(0, ChargeRun.drawn(0)); assertEquals(0, ChargeRun.drawn(ChargeRun.HOLD - 1)); assertEquals(1, ChargeRun.drawn(ChargeRun.HOLD + 2.5F)); assertEquals(0, ChargeRun.drawn(ChargeRun.HOLD + 9)); assertEquals(0, ChargeRun.drawn(-500)); assertEquals(0, ChargeRun.drawn(1.0E9F));
        for (float age = 0; age < 14; age += .1F) { assertTrue(Math.abs(ChargeRun.drawn(age + .1F) - ChargeRun.drawn(age)) < .06F, "It never jerks, at " + age); }
    }
    @Test void everyoneIsThrownToTheSideTheyStandOn() {
        assertEquals(1, ChargeRun.side(.6, 3)); assertEquals(-1, ChargeRun.side(-.6, 3)); assertEquals(ChargeRun.side(.05, 8), ChargeRun.side(-.05, 8), "In the very middle all clients agree"); assertNotEquals(ChargeRun.side(0, 8), ChargeRun.side(0, 9));
    }
}
