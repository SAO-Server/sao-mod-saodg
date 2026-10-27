package cn.saodg.domain.puzzle;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PuzzleTest {
    @Test
    void runeFailureResetsAndCompletionIsIdempotent() {
        var puzzle = new PuzzleProgress("runes", 9, 1); UUID actor = UUID.randomUUID();
        assertFalse(puzzle.interact((puzzle.sequence().get(0) + 1) % 3, actor, 0)); assertTrue(puzzle.failed()); assertEquals(0, puzzle.progress());
        for (int control : puzzle.sequence()) { puzzle.interact(control, actor, 1); }
        assertTrue(puzzle.completed()); assertFalse(puzzle.interact(0, actor, 2)); puzzle.reset(); assertTrue(puzzle.completed());
    }
    @Test
    void rayTraceRequiresConnectedMirrorsAndEveryInitialSeedIsSolvable() {
        assertTrue(PuzzleProgress.beamConnected(new int[] {0, 0, 1}));
        for (int bits = 0; bits < 8; bits++) {
            assertEquals(bits == 4, PuzzleProgress.beamConnected(new int[] {bits & 1, bits >> 1 & 1, bits >> 2 & 1}));
        }
        for (int seed = 0; seed < 10000; seed++) {
            var puzzle = new PuzzleProgress("light", seed, 1); UUID player = new UUID(0, seed);
            assertFalse(puzzle.completed());
            for (int i = 0; i < 3; i++) { if (puzzle.mirrors().get(i) != (i == 2 ? 1 : 0)) { puzzle.interact(i, player, i); } }
            assertTrue(puzzle.completed());
        }
    }
    @Test
    void soloSealsUseSequenceAndMultiplayerSealsRequireDistinctActorsInWindow() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var solo = new PuzzleProgress("seals", 1, 1);
        for (int control : solo.sequence()) { solo.interact(control, a, control); } assertTrue(solo.completed());
        var party = new PuzzleProgress("seals", 1, 2);
        party.interact(0, a, 0); party.interact(1, a, 1); party.interact(2, a, 2); assertFalse(party.completed());
        assertTrue(party.interact(1, b, 3));
        var expired = new PuzzleProgress("seals", 1, 2);
        expired.interact(0, a, 0); expired.interact(1, b, 101); expired.interact(2, b, 102);
        assertFalse(expired.completed()); assertTrue(expired.failed()); assertTrue(expired.interact(0, a, 103));
    }
}
