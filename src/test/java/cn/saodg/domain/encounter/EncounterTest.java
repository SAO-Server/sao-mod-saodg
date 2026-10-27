package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class EncounterTest {
    @Test
    void onlyFinalUncanceledRegisteredDeathsAdvanceAndDuplicatesAreHarmless() {
        UUID id = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        var progress = new EncounterProgress(id, 1); progress.beginWave(Set.of(first, second));
        assertFalse(progress.confirmDeath(UUID.randomUUID(), first, false, true));
        assertFalse(progress.confirmDeath(id, UUID.randomUUID(), false, true));
        assertFalse(progress.confirmDeath(id, first, true, true));
        assertFalse(progress.confirmDeath(id, first, false, false));
        assertTrue(progress.confirmDeath(id, first, false, true));
        assertFalse(progress.confirmDeath(id, first, false, true));
        assertEquals(EncounterProgress.State.ACTIVE, progress.state());
        assertTrue(progress.confirmDeath(id, second, false, true));
        assertEquals(EncounterProgress.State.COMPLETED, progress.state());
    }
    @Test
    void missingEntityRequiresRepairRatherThanClearing() {
        UUID enemy = UUID.randomUUID(); var progress = new EncounterProgress(UUID.randomUUID(), 1); progress.beginWave(Set.of(enemy));
        progress.missing(enemy);
        assertEquals(EncounterProgress.State.REPAIR_REQUIRED, progress.state());
        assertTrue(progress.confirmed().isEmpty());
    }
    @Test
    void wavesCannotOverlapOrReuseAnyPreviousEntity() {
        UUID id = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        var progress = new EncounterProgress(id, 3); progress.beginWave(Set.of(first));
        assertThrows(IllegalStateException.class, () -> progress.beginWave(Set.of(second)));
        progress.confirmDeath(id, first, false, true); progress.beginWave(Set.of(second));
        progress.confirmDeath(id, second, false, true);
        assertThrows(IllegalStateException.class, () -> progress.beginWave(Set.of(first)));
        UUID third = UUID.randomUUID(); progress.beginWave(Set.of(third)); progress.confirmDeath(id, third, false, true);
        assertEquals(EncounterProgress.State.COMPLETED, progress.state());
    }
    @Test
    void burstDamageCannotSkipBossMechanics() {
        var boss = new SentinelStages();
        assertEquals(30, boss.permittedDamage(100, 100, 999));
        assertTrue(boss.observeHealth(70, 100)); assertEquals(SentinelStages.Phase.SEALS, boss.phase());
        assertEquals(0, boss.permittedDamage(70, 100, 999)); assertFalse(boss.finalDeath());
        assertTrue(boss.activateSeal(0, false)); assertFalse(boss.activateSeal(0, false));
        boss.activateSeal(1, false); assertFalse(boss.releaseSeals(false)); assertTrue(boss.releaseSeals(true));
        assertEquals(35, boss.permittedDamage(70, 100, 999)); assertTrue(boss.observeHealth(35, 100));
        assertEquals(999, boss.permittedDamage(35, 100, 999)); assertTrue(boss.finalDeath()); assertFalse(boss.finalDeath());
        assertEquals(0, boss.permittedDamage(0, 100, 999));
    }
}
