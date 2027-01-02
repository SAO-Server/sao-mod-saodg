package cn.saodg.domain.run;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Set;

import static cn.saodg.domain.run.RunPhase.*;
import static org.junit.jupiter.api.Assertions.*;

class RunPhaseTest {
    @ParameterizedTest
    @EnumSource(RunPhase.class)
    void validatesEveryPhasePair(RunPhase from) {
        Set<RunPhase> permitted = switch (from) {
            case LOBBY -> Set.of(GENERATING, ABORTED);
            case GENERATING -> Set.of(READY, ABORTED);
            case READY -> Set.of(EXPLORING, ABORTED);
            case EXPLORING -> Set.of(BOSS_READY, FAILED, ABORTED);
            case BOSS_READY -> Set.of(BOSS_ACTIVE, FAILED, ABORTED);
            case BOSS_ACTIVE -> Set.of(SETTLING, FAILED, ABORTED);
            case SETTLING -> Set.of(RETURNING, ABORTED);
            case FAILED, ABORTED -> Set.of(RETURNING);
            case RETURNING -> Set.of(CLEANING);
            case CLEANING -> Set.of(CLOSED);
            case CLOSED -> Set.of();
        };
        for (RunPhase to : RunPhase.values()) {
            assertEquals(permitted.contains(to), from.canTransitionTo(to), from + " -> " + to);
        }
    }

    @Test
    void completeRunCannotReenterCombat() {
        RunPhase current = LOBBY;
        for (RunPhase next : new RunPhase[] {GENERATING, READY, EXPLORING, BOSS_READY, BOSS_ACTIVE,
                SETTLING, RETURNING, CLEANING, CLOSED}) {
            assertTrue(current.canTransitionTo(next), current + " -> " + next);
            current = next;
        }
        assertFalse(current.canTransitionTo(BOSS_ACTIVE));
    }

    @ParameterizedTest
    @EnumSource(RunPhase.class)
    void everyCombatPhaseCanFailAndEveryUnsealedPhaseCanAbort(RunPhase phase) {
        boolean timed = phase == EXPLORING || phase == BOSS_READY || phase == BOSS_ACTIVE;
        assertEquals(timed, phase.isCombatTimed());
        assertEquals(timed, phase.canTransitionTo(FAILED));
        boolean unsealed = switch (phase) {
            case LOBBY, GENERATING, READY, EXPLORING, BOSS_READY, BOSS_ACTIVE, SETTLING -> true;
            default -> false;
        };
        assertEquals(unsealed, phase.canTransitionTo(ABORTED));
    }

    @Test
    void failureAndAbortMustReturnBeforeCleanup() {
        for (RunPhase terminal : new RunPhase[] {FAILED, ABORTED}) {
            assertFalse(terminal.canTransitionTo(CLEANING));
            assertTrue(terminal.canTransitionTo(RETURNING));
            assertFalse(terminal.canTransitionTo(SETTLING));
        }
    }
}
