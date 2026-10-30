package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class RoomEnemyRosterTest {
    @Test void seededWavesVaryAcrossRunsAndNeverMixBossesOrUnapprovedFactories() {
        for (boolean nativeEntities : new boolean[] {false, true}) {
            for (boolean vanilla : new boolean[] {false, true}) {
                Set<String> seen = new HashSet<>();
                for (int seed = 0; seed < 200; seed++) {
                    var first = RoomEnemyRoster.random(seed, 3, 1); var replay = RoomEnemyRoster.random(seed, 3, 1);
                    for (int i = 0; i < 4; i++) {
                        String selected = RoomEnemyRoster.select(first, nativeEntities, vanilla, false);
                        assertEquals(selected, RoomEnemyRoster.select(replay, nativeEntities, vanilla, false));
                        assertNotEquals(NativeEncounterIds.FINAL_BOSS, selected); seen.add(selected);
                    }
                }
                assertEquals(new HashSet<>(nativeEntities ? NativeEncounterIds.ORDINARY : vanilla ? RoomEnemyRoster.VANILLA : RoomEnemyRoster.CONSTRUCTS), seen);
            }
        }
    }
    @Test void nativeMinibossDrawNeverFallsIntoOrdinaryOrFinalBossPools() {
        var random = RoomEnemyRoster.random(1234, 5, 2); var seen = new HashSet<String>();
        for (int i = 0; i < 100; i++) {
            var selected = RoomEnemyRoster.select(random, true, false, true);
            assertTrue(NativeEncounterIds.approved(selected)); assertTrue(NativeEncounterIds.MINIBOSSES.contains(selected)); seen.add(selected);
        }
        assertEquals(new HashSet<>(NativeEncounterIds.MINIBOSSES), seen);
    }
}
