package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class NativeEncounterIdsTest {
    @Test void nativePoolsCoverBothModsAndKeepFinalBossSeparate() {
        var ordinary = new HashSet<String>(); var minibosses = new HashSet<String>();
        for (int room = 0; room < 20; room++) { for (int wave = 0; wave < 4; wave++) {
            ordinary.add(NativeEncounterIds.select(room, wave, 0, false));
            minibosses.add(NativeEncounterIds.select(room, wave, 0, true));
        } }
        assertEquals(new HashSet<>(NativeEncounterIds.ORDINARY), ordinary);
        assertEquals(new HashSet<>(NativeEncounterIds.MINIBOSSES), minibosses);
        assertFalse(ordinary.contains(NativeEncounterIds.FINAL_BOSS)); assertFalse(minibosses.contains(NativeEncounterIds.FINAL_BOSS));
        assertFalse(NativeEncounterIds.approved("cataclysm:ignis"));
        assertFalse(NativeEncounterIds.approved("mod_1cab0b39:unknown"));
    }
}
