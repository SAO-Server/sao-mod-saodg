package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpawnPlacementPolicyTest {
    @Test void avoidancePrefersOutsideRadiusThenFarthestSafeSpotWithoutPlayersItRetainsDistribution() {
        var policy = SpawnPlacementPolicy.DEFAULT;
        assertTrue(policy.score(16, 0, false, 16) > policy.score(0, 10000, true, 15.99));
        assertTrue(policy.score(16, 0, false, 12) > policy.score(0, 10000, true, 3));
        assertEquals(10_001_024, policy.score(0, 1024, true, Double.POSITIVE_INFINITY));
        assertTrue(SpawnPlacementPolicy.LEGACY.score(0, 1024, true, 0) > SpawnPlacementPolicy.LEGACY.score(0, 1024, false, 100));
        assertEquals(1024, new SpawnPlacementPolicy(.15, 0, false).score(0, 1024, true, 0));
    }

    @Test void frozenPolicySurvivesProfileReplacementAndRejectsInvalidBounds() {
        var policy = new SpawnPlacementPolicy(1.25, 12, false);
        var tuning = new EncounterTuning("AUTO", 0, 1, 1, true, EncounterProfile.LEGACY, policy);
        assertEquals(policy, tuning.withProfile(EncounterProfile.LEGACY).placement());
        assertThrows(IllegalArgumentException.class, () -> new SpawnPlacementPolicy(Double.NaN, 4, true));
        assertThrows(IllegalArgumentException.class, () -> new SpawnPlacementPolicy(.15, Double.POSITIVE_INFINITY, true));
        assertThrows(IllegalArgumentException.class, () -> new SpawnPlacementPolicy(-.01, 4, true));
        assertThrows(IllegalArgumentException.class, () -> new SpawnPlacementPolicy(2.01, 4, true));
        assertThrows(IllegalArgumentException.class, () -> new SpawnPlacementPolicy(.15, 16.01, true));
        assertThrows(IllegalArgumentException.class, () -> new EncounterTuning("AUTO", 0, 1, 1, true, EncounterProfile.LEGACY, null));
    }
}
