package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EncounterTuningTest {
    @Test void configuredCountsKeepMandatoryStarsAndBoundOptionalSurvivorsAcrossWaves() {
        for (int waves = 1; waves <= 64; waves++) {
            for (int requested = 0; requested <= 16; requested++) {
                var tuning = new EncounterTuning("minecraft:zombie", requested, 2, 1.5, false);
                int count = tuning.population(5, 1, 3, waves);
                assertTrue(count >= 3 && count <= 16);
                assertTrue((count - 3) * waves <= 48);
            }
        }
        assertEquals(3, new EncounterTuning("AUTO", 1, 1, 1, true).population(5, 1, 3, 10));
        assertThrows(IllegalArgumentException.class, () -> new EncounterTuning("minecraft:wither", 1, 1, 1, true));
        assertThrows(IllegalArgumentException.class, () -> new EncounterTuning("AUTO", 17, 1, 1, true));
        assertThrows(IllegalArgumentException.class, () -> new EncounterTuning("AUTO", 1, Double.NaN, 1, true));
    }
}
