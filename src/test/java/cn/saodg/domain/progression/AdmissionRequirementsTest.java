package cn.saodg.domain.progression;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AdmissionRequirementsTest {
    private static final AdmissionRequirements.Route TRIAL = new AdmissionRequirements.Route("saodg:ruins_01", "trial");
    private static final AdmissionRequirements.Route STANDARD = new AdmissionRequirements.Route("saodg:ruins_01", "standard");
    private static final AdmissionRequirements.Route ELITE = new AdmissionRequirements.Route("saodg:ruins_01", "elite");

    @Test
    void everyConfiguredPrerequisiteMustMatchItsExactRoute() {
        var rule = new AdmissionRequirements(3, List.of(new AdmissionRequirements.Clear(TRIAL, 1), new AdmissionRequirements.Clear(STANDARD, 2)));
        assertEquals(AdmissionRequirements.Failure.LEVEL, rule.check(2, route -> 99));
        assertEquals(AdmissionRequirements.Failure.CLEARS, rule.check(3, route -> route.equals(ELITE) ? 99 : 0));
        assertEquals(AdmissionRequirements.Failure.CLEARS, rule.check(3, route -> 1));
        assertEquals(AdmissionRequirements.Failure.NONE, rule.check(3, route -> route.equals(STANDARD) ? 2 : 1));
    }
    @Test
    void aValidEntryChainIsAcceptedButCyclesAndMissingContentAreRejected() {
        var standard = new AdmissionRequirements(1, List.of(new AdmissionRequirements.Clear(TRIAL, 1)));
        var elite = new AdmissionRequirements(1, List.of(new AdmissionRequirements.Clear(STANDARD, 1)));
        assertDoesNotThrow(() -> AdmissionRequirements.validateGraph(Map.of(TRIAL, AdmissionRequirements.open(), STANDARD, standard, ELITE, elite)));
        assertThrows(IllegalArgumentException.class, () -> AdmissionRequirements.validateGraph(Map.of(STANDARD, standard)));
        assertThrows(IllegalArgumentException.class, () -> AdmissionRequirements.validateGraph(Map.of(TRIAL,
                new AdmissionRequirements(1, List.of(new AdmissionRequirements.Clear(STANDARD, 1))), STANDARD, standard)));
        assertThrows(IllegalArgumentException.class, () -> AdmissionRequirements.validateGraph(Map.of(TRIAL, new AdmissionRequirements(2, List.of()))));
    }
    @Test
    void typoLikeOrDuplicatedRequirementsCannotSilentlyBecomeAnOpenRoute() {
        assertThrows(IllegalArgumentException.class, () -> new AdmissionRequirements(0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AdmissionRequirements(21, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AdmissionRequirements.Clear(TRIAL, 0));
        assertThrows(IllegalArgumentException.class, () -> new AdmissionRequirements(1, List.of(new AdmissionRequirements.Clear(TRIAL, 1), new AdmissionRequirements.Clear(TRIAL, 2))));
    }
}
