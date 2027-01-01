package cn.saodg.client.combat;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DischargeComfortTest {
    @Test void everyReducedFrameKeepsTheSameLightningPath() {
        for (float age = 0; age < Discharge.LIFE; age += 1F / 16) {
            assertEquals(0, Discharge.beat(age, 0));
            assertEquals(0, Discharge.beat(age, .25F));
            assertEquals((int) age, Discharge.beat(age, 1));
        }
    }

    @Test void theDetailedCoreDoesNotOverbrightenAtZero() {
        assertEquals(1, Discharge.brightness(0));
        assertEquals(1.1F, Discharge.brightness(.25F), 1e-5);
        assertEquals(2.6F, Discharge.brightness(1), 1e-5);
    }

    @Test void plainGeometryRemainsCyanAndTheFullCastKeepsItsWhiteCenter() {
        var normal = Discharge.core(1);
        assertEquals(new Vector3f(1), normal);
        for (float flash : new float[]{0, .25F}) {
            var tint = Discharge.core(flash);
            assertTrue(tint.x < .52F && tint.y > .7F && tint.z > .95F);
            assertTrue(tint.z > tint.y && tint.y > tint.x + .30F);
            assertTrue((.21 * tint.x + .72 * tint.y + .07 * tint.z) < .8);
        }
        assertEquals(new Vector3f(1), normal);
    }
}
