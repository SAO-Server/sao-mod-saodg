package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MinibossDefinitionTest {
    private static final EnemyBehavior ROLE = new EnemyBehavior(EnemyBehavior.Role.VANGUARD, 24, 32, 4, 3, 1, 50, 1, .2, false);

    @Test void minibossOccupiesARequiredSlotAndKeepsItsBudgetInVanillaMode() {
        var mini = new EncounterDefinition.Miniboss(0, "entity.saodg.miniboss.ruin_warden", 90, 5);
        var wave = new EncounterDefinition.Wave("saodg:ruins_enemy", 4, 40, 4, 0, 6000, List.of(ROLE), 2, mini);
        assertTrue(wave.isMiniboss(0)); assertFalse(wave.isMiniboss(1));
        assertEquals(90, wave.baseHealth(0, true)); assertEquals(5, wave.baseAttack(0, true));
        assertEquals(20, wave.baseHealth(1, true)); assertEquals(3, wave.baseAttack(1, true));
        assertEquals(40, wave.baseHealth(1, false)); assertEquals(4, wave.baseAttack(1, false));
        assertThrows(IllegalArgumentException.class, () -> new EncounterDefinition.Wave("saodg:ruins_enemy", 4, 40, 4, 0, 6000, List.of(ROLE), 2,
                new EncounterDefinition.Miniboss(2, mini.name(), 90, 5)));
        assertThrows(IllegalArgumentException.class, () -> new EncounterDefinition.Wave("saodg:ruins_enemy", 4, 40, 4, 0, 6000, List.of(), 2, mini));
    }

    @Test void legacyWaveHasNoMinibossAndMalformedBudgetsAreRejected() {
        var old = new EncounterDefinition.Wave("saodg:ruins_enemy", 2, 40, 4, 0, 6000);
        assertFalse(old.isMiniboss(0)); assertEquals(20, old.baseHealth(0, true));
        assertThrows(IllegalArgumentException.class, () -> new EncounterDefinition.Miniboss(0, "arbitrary.key", 90, 5));
        assertThrows(IllegalArgumentException.class, () -> new EncounterDefinition.Miniboss(0, "entity.saodg.miniboss.warden", Double.NaN, 5));
    }
}
