package cn.saodg.domain.run;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Set;

import static cn.saodg.domain.run.RunLifecycle.Status.*;
import static cn.saodg.domain.run.RunPhase.*;
import static org.junit.jupiter.api.Assertions.*;

class RunLifecycleTest {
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
            var result = new RunLifecycle(from, 7).transition(7, to);
            assertEquals(permitted.contains(to) ? APPLIED : INVALID_TRANSITION,
                    result.status(), from + " -> " + to);
        }
    }

    @Test
    void completeRunCannotReenterCombat() {
        RunLifecycle state = RunLifecycle.lobby();
        for (RunPhase next : new RunPhase[] {GENERATING, READY, EXPLORING, BOSS_READY, BOSS_ACTIVE,
                SETTLING, RETURNING, CLEANING, CLOSED}) {
            RunLifecycle.Transition transition = state.transition(state.revision(), next);
            assertEquals(APPLIED, transition.status());
            assertEquals(state.revision() + 1, transition.state().revision());
            state = transition.state();
        }
        assertEquals(INVALID_TRANSITION, state.transition(state.revision(), BOSS_ACTIVE).status());
    }

    @Test
    void duplicateCallbackHasNoSecondTransition() {
        RunLifecycle state = RunLifecycle.lobby().transition(0, GENERATING).state();
        RunLifecycle.Transition replay = state.transition(0, GENERATING);
        assertEquals(ALREADY_APPLIED, replay.status());
        assertSame(state, replay.state());
        assertEquals(STALE_REVISION, state.transition(0, READY).status());
        assertEquals(STALE_REVISION, state.transition(2, READY).status());
        assertEquals(INVALID_TRANSITION, state.transition(1, GENERATING).status());
    }

    @Test
    void outOfOrderOldCallbackCannotUndoProgress() {
        RunLifecycle state = RunLifecycle.lobby().transition(0, GENERATING).state()
                .transition(1, READY).state();
        assertEquals(STALE_REVISION, state.transition(0, GENERATING).status());
        assertEquals(READY, state.phase());
        assertEquals(INVALID_TRANSITION, state.transition(2, SETTLING).status());
    }

    @ParameterizedTest
    @EnumSource(RunPhase.class)
    void everyCombatPhaseCanFailAndEveryUnsealedPhaseCanAbort(RunPhase phase) {
        RunLifecycle state = new RunLifecycle(phase, 8);
        boolean timed = phase == EXPLORING || phase == BOSS_READY || phase == BOSS_ACTIVE;
        assertEquals(timed, phase.isCombatTimed());
        assertEquals(timed ? APPLIED : INVALID_TRANSITION, state.transition(8, FAILED).status());
        boolean unsealed = switch (phase) {
            case LOBBY, GENERATING, READY, EXPLORING, BOSS_READY, BOSS_ACTIVE, SETTLING -> true;
            default -> false;
        };
        assertEquals(unsealed ? APPLIED : INVALID_TRANSITION, state.transition(8, ABORTED).status());
    }

    @Test
    void failureAndAbortMustReturnBeforeCleanup() {
        for (RunPhase terminal : new RunPhase[] {FAILED, ABORTED}) {
            RunLifecycle state = new RunLifecycle(terminal, 5);
            assertEquals(INVALID_TRANSITION, state.transition(5, CLEANING).status());
            assertEquals(APPLIED, state.transition(5, RETURNING).status());
            assertEquals(INVALID_TRANSITION, state.transition(5, SETTLING).status());
        }
    }
}
