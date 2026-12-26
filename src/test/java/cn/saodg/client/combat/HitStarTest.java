package cn.saodg.client.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitStarTest {
    @Test void itIsThereInFullAtOnceAndHolds() {
        assertEquals(1, HitStar.thin(0, HitStar.HOLD)); assertEquals(1, HitStar.thin(HitStar.HOLD, HitStar.HOLD)); assertEquals(1, HitStar.thin(ChargeRun.HOLD, ChargeRun.HOLD));
    }
    @Test void itDiesByGettingThinner() {
        float last = 1;
        for (float age = HitStar.HOLD + .25F; age < HitStar.HOLD + HitStar.THIN; age += .25F) { float now = HitStar.thin(age, HitStar.HOLD); assertTrue(now < last, "at " + age); last = now; }
        assertEquals(0, HitStar.thin(HitStar.HOLD + HitStar.THIN, HitStar.HOLD), 1.0E-4F);
    }
}
