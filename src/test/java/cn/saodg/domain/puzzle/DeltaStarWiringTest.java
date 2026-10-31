package cn.saodg.domain.puzzle;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static cn.saodg.domain.puzzle.DeltaStarWiring.Terminal.*;
import static org.junit.jupiter.api.Assertions.*;

class DeltaStarWiringTest {
    @Test void optionalMotorRequiresYThenDeltaAndNeverReopensRoomCompletion() {
        UUID solver = new UUID(0, 1), engineer = new UUID(0, 2);
        var puzzle = new PuzzleProgress("circuit", 8, 2);
        assertFalse(puzzle.startMotor(engineer)); // Initial delta is not a bonus.
        assertFalse(puzzle.circuitBonusCompleted());
        for (int i = 0; i < 3; i++) { puzzle.interact(i, solver, 0); puzzle.interact(i, solver, 1); }
        assertTrue(puzzle.completed()); assertTrue(puzzle.canStartMotor());
        assertFalse(puzzle.startMotor(null)); assertTrue(puzzle.startMotor(engineer));
        long revision = puzzle.revision(); assertFalse(puzzle.startMotor(engineer));
        puzzle.reset(); assertEquals(revision, puzzle.revision());
        for (int i = 0; i < 3; i++) {
            assertFalse(puzzle.interact(i, engineer, 2)); assertEquals(1, puzzle.controlValues().get(i));
            assertFalse(puzzle.interact(i, engineer, 3)); assertEquals(0, puzzle.controlValues().get(i));
            assertTrue(puzzle.completed()); assertFalse(puzzle.shortCircuited());
            assertEquals(i == 2, puzzle.circuitBonusCompleted());
        }
        assertEquals(java.util.Set.of(solver), puzzle.contributors());
        assertEquals(java.util.Set.of(engineer), puzzle.bonusContributors());
        assertEquals(List.of(1, 1, 1), puzzle.displayValues());
        revision = puzzle.revision(); puzzle.interact(0, solver, 4); puzzle.reset();
        assertFalse(puzzle.startMotor(solver)); assertEquals(revision, puzzle.revision());
    }

    @Test void motorShortCircuitKeepsYCreditButPermanentlyLosesBonus() {
        UUID actor = new UUID(0, 1); var puzzle = new PuzzleProgress("circuit", 8, 1);
        for (int i = 0; i < 3; i++) { puzzle.interact(i, actor, 0); puzzle.interact(i, actor, 1); }
        puzzle.startMotor(actor);
        for (int i = 0; i < 3; i++) { puzzle.interact(0, actor, i + 2); }
        assertTrue(puzzle.shortCircuited()); assertTrue(puzzle.completed()); assertEquals(3, puzzle.progress());
        assertEquals(java.util.Set.of(actor), puzzle.contributors()); assertTrue(puzzle.bonusContributors().isEmpty());
        assertFalse(puzzle.circuitBonusCompleted()); long revision = puzzle.revision();
        puzzle.reset(); puzzle.interact(0, actor, 8); assertFalse(puzzle.startMotor(actor)); assertEquals(revision, puzzle.revision());
    }

    @Test void onlyTheIsolatedThreeDeltaBridgesPassDeltaValidation() {
        for (int u = 0; u < 4; u++) { for (int v = 0; v < 4; v++) { for (int w = 0; w < 4; w++) {
            assertEquals(u == 0 && v == 0 && w == 0, DeltaStarWiring.isDelta(DeltaStarWiring.bridges(List.of(u, v, w))));
        } } }
        var grounded = new java.util.ArrayList<>(DeltaStarWiring.bridges(List.of(0, 0, 0)));
        grounded.add(wire(U2, STAR)); assertFalse(DeltaStarWiring.isDelta(grounded));
    }
    private static DeltaStarWiring.Bridge wire(DeltaStarWiring.Terminal a, DeltaStarWiring.Terminal b) {
        return new DeltaStarWiring.Bridge(a, b);
    }

    @Test void initialDeltaUsesTheThreeCrossWindingBridges() {
        assertEquals(List.of(wire(U2, V1), wire(V2, W1), wire(W2, U1)), DeltaStarWiring.bridges(List.of(0, 0, 0)));
        assertFalse(DeltaStarWiring.isStar(DeltaStarWiring.bridges(List.of(0, 0, 0))));
        assertEquals(List.of(0, 0, 0), DeltaStarWiring.starConnections(List.of(0, 0, 0)));
    }

    @Test void starRequiresCommonEndsAndThreeSeparateSupplyStarts() {
        assertTrue(DeltaStarWiring.isStar(List.of(wire(U2, V2), wire(W2, V2))));
        assertTrue(DeltaStarWiring.isStar(List.of(wire(STAR, W2), wire(V2, STAR), wire(STAR, U2))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, U1), wire(V2, U1), wire(W2, U1))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, STAR), wire(V2, STAR))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, V2), wire(V2, W2), wire(U1, V1))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, STAR), wire(V2, STAR), wire(W2, STAR), wire(STAR, W1))));
    }

    @Test void all64SwitchPositionsHaveExactlyOneValidStarConfiguration() {
        int solutions = 0;
        for (int u = 0; u < 4; u++) { for (int v = 0; v < 4; v++) { for (int w = 0; w < 4; w++) {
            var state = List.of(u, v, w);
            boolean expected = u == 2 && v == 2 && w == 2;
            assertEquals(expected, DeltaStarWiring.isStar(DeltaStarWiring.bridges(state)), state.toString());
            if (expected) { solutions++; }
        } } }
        assertEquals(1, solutions);
        assertTrue(DeltaStarWiring.bridges(List.of(1, 1, 1)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> DeltaStarWiring.target(3, 0));
        assertThrows(IllegalArgumentException.class, () -> DeltaStarWiring.target(0, 4));
        assertThrows(IllegalArgumentException.class, () -> wire(U1, U1));
        assertThrows(IllegalArgumentException.class, () -> wire(null, U1));
    }

    @Test void resetReturnsToDeltaAndOnlyEffectiveEditorsEarnCompletion() {
        UUID spammer = new UUID(0, 1), solver = new UUID(0, 2);
        var puzzle = new PuzzleProgress("circuit", 8, 2);
        puzzle.interact(0, spammer, 0); puzzle.reset();
        assertEquals(List.of(0, 0, 0), puzzle.controlValues());
        puzzle.interact(1, solver, 6); puzzle.reset();
        assertEquals(DeltaStarWiring.bridges(List.of(0, 0, 0)), DeltaStarWiring.bridges(puzzle.controlValues()));
        for (int i = 0; i < 3; i++) { puzzle.interact(i, solver, 10); puzzle.interact(i, solver, 11); }
        assertTrue(puzzle.completed()); assertEquals(3, puzzle.progress());
        assertEquals(java.util.Set.of(solver), puzzle.contributors());
        long revision = puzzle.revision(); puzzle.reset(); puzzle.interact(0, spammer, 12);
        assertEquals(revision, puzzle.revision()); assertEquals(List.of(2, 2, 2), puzzle.controlValues());
    }
    @Test void phaseShortsAndBypassedWindingsFailPermanentlyButDeltaAndStarAreSafe() {
        assertFalse(DeltaStarWiring.shortCircuit(DeltaStarWiring.bridges(List.of(0, 0, 0))));
        assertFalse(DeltaStarWiring.shortCircuit(DeltaStarWiring.bridges(List.of(2, 2, 2))));
        assertTrue(DeltaStarWiring.shortCircuit(List.of(wire(U1, V1))));
        for (int i = 0; i < 3; i++) {
            var puzzle = new PuzzleProgress("circuit", 7, 1); UUID actor = new UUID(0, 1);
            puzzle.interact(i, actor, 0); puzzle.interact(i, actor, 1);
            assertFalse(puzzle.shortCircuited()); puzzle.interact(i, actor, 2);
            assertTrue(puzzle.shortCircuited()); assertTrue(puzzle.failed()); assertTrue(puzzle.failureRecorded());
            assertFalse(puzzle.completed()); assertTrue(puzzle.contributors().isEmpty());
            long revision = puzzle.revision(); var controls = puzzle.controlValues();
            puzzle.reset(); puzzle.interact(i, actor, 3);
            assertEquals(revision, puzzle.revision()); assertEquals(controls, puzzle.controlValues());
        }
    }
}
