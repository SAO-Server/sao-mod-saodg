package cn.saodg.domain.puzzle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StatePuzzleTest {
    @Test void everySeedHasASolutionAndOnlyTheDeclaredPhysicalGoalCompletes() {
        UUID actor = new UUID(0, 1);
        for (String type : List.of("balance", "flow", "circuit")) {
            int radix = type.equals("flow") ? 3 : 4;
            for (int seed = 0; seed < 128; seed++) {
                boolean solved = false;
                for (int encoded = 0; encoded < radix * radix * radix; encoded++) {
                    var puzzle = new PuzzleProgress(type, seed, 2); assertFalse(puzzle.completed());
                    int remaining = encoded;
                    for (int control = 0; control < 3; control++) {
                        int count = remaining % radix; remaining /= radix;
                        for (int step = 0; step < count; step++) {
                            puzzle.interact(control, actor, step);
                            assertEquals(puzzle.displayValues().equals(puzzle.targetValues()), puzzle.completed(), type + "/" + seed);
                        }
                    }
                    if (puzzle.completed()) {
                        solved = true; assertEquals(Set.of(actor), puzzle.contributors());
                        long revision = puzzle.revision(); var displayed = puzzle.displayValues();
                        assertFalse(puzzle.interact(0, actor, 100)); puzzle.reset();
                        assertEquals(revision, puzzle.revision()); assertEquals(displayed, puzzle.displayValues());
                    }
                }
                assertTrue(solved, type + " seed=" + seed);
            }
        }
    }

    @Test void resetRestoresTheSameBoardAndInvalidInputNeverMutatesIt() {
        UUID actor = UUID.randomUUID();
        for (String type : List.of("balance", "flow", "circuit")) {
            var puzzle = new PuzzleProgress(type, 7, 1); var initial = puzzle.displayValues(); var target = puzzle.targetValues();
            long revision = puzzle.revision(); assertFalse(puzzle.interact(-1, actor, 0)); assertFalse(puzzle.interact(3, actor, 0));
            assertFalse(puzzle.interact(0, null, 0)); assertFalse(puzzle.interact(0, actor, -1)); assertEquals(revision, puzzle.revision());
            puzzle.interact(0, actor, 0);
            if (!puzzle.completed()) {
                puzzle.reset(); assertEquals(initial, puzzle.displayValues()); assertEquals(target, puzzle.targetValues());
                assertEquals(List.of(0, 0, 0), puzzle.controlValues()); assertTrue(puzzle.contributors().isEmpty());
            }
            assertThrows(UnsupportedOperationException.class, () -> puzzle.controlValues().set(0, 3));
        }
    }

    @Test void restoredMirrorDoesNotForgeParticipationInSomeoneElsesSolution() {
        UUID spammer = new UUID(0, 1), solver = new UUID(0, 2);
        var puzzle = new PuzzleProgress("light", 0, 2);
        for (long seed = 0; seed < 100; seed++) {
            var candidate = new PuzzleProgress("light", seed, 2);
            long wrong = java.util.stream.IntStream.range(0, 3).filter(i -> candidate.mirrors().get(i) != (i == 2 ? 1 : 0)).count();
            if (wrong >= 2) { puzzle = candidate; break; }
        }
        var initial = puzzle.mirrors(); puzzle.interact(0, spammer, 0); puzzle.interact(0, spammer, 1); assertEquals(initial, puzzle.mirrors());
        for (int i = 0; i < 3; i++) { if (puzzle.mirrors().get(i) != (i == 2 ? 1 : 0)) { puzzle.interact(i, solver, 2); } }
        assertTrue(puzzle.completed()); assertEquals(Set.of(solver), puzzle.contributors());
    }
}
