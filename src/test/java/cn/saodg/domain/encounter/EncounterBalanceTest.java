package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EncounterBalanceTest {
    @Test void roomAreaIncreasesPopulationWithinTheWaveBodyLimit() {
        assertEquals(12, EncounterBalance.population(4, 1));
        assertEquals(18, EncounterBalance.population(4, 3));
        assertEquals(24, EncounterBalance.population(4, 5));
        assertEquals(16, EncounterBalance.population(16, 1));
        assertEquals(EncounterBalance.WAVE_CAP, EncounterBalance.population(EncounterBalance.WAVE_CAP, 36));
    }

    @Test void starOnlyClearsCannotExhaustTheRunBudgetAcrossCurrentLongRoutes() {
        for (int waves : new int[]{8, 13, 16}) {
            int optional = 0;
            for (int wave = 0; wave < waves; wave++) {
                int starred = wave % 3 == 0 ? 3 : 2;
                int count = EncounterBalance.population(4, 5, starred, waves);
                assertTrue(count >= 5 && count > 4);
                optional += count - starred;
                assertTrue(optional + starred + 2 <= EncounterBalance.RUN_CAP);
            }
            assertTrue(optional <= EncounterBalance.OPTIONAL_BUDGET);
        }
    }
}
