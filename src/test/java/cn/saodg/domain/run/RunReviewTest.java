package cn.saodg.domain.run;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RunReviewTest {
    @Test void progressHasBoundedTotalsAndUnknownNeverMasqueradesAsZeroCompletion() {
        assertFalse(RunReview.Progress.unknown().known());
        assertThrows(IllegalArgumentException.class, () -> new RunReview.Progress(false, 1, 3, 0, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RunReview.Progress(true, 4, 3, 0, 0, 0, 0, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> new RunReview.Progress(true, 0, 0, 0, 0, 0, 0, 2, 1));
        var valid = new RunReview.Progress(true, 2, 5, 1, 2, 3, 11, 4, 15); assertEquals(11, valid.secretTotal());
    }
    @Test void rosterIsFrozenAndPresenceCannotExceedTheReviewedRun() {
        UUID player = UUID.randomUUID(); var members = new HashMap<>(Map.of(player, new RunReview.Member(30, 1)));
        var review = create(RunReview.Outcome.FAILED, RunPhase.EXPLORING, members); members.clear();
        assertEquals(1, review.members().size()); assertThrows(UnsupportedOperationException.class, () -> review.members().clear());
        assertThrows(IllegalArgumentException.class, () -> create(RunReview.Outcome.FAILED, RunPhase.GENERATING, Map.of(player, new RunReview.Member(0, 0))));
        assertThrows(IllegalArgumentException.class, () -> create(RunReview.Outcome.FAILED, RunPhase.BOSS_ACTIVE, Map.of(player, new RunReview.Member(101, 1))));
        assertDoesNotThrow(() -> create(RunReview.Outcome.ABORTED, RunPhase.GENERATING, Map.of(player, new RunReview.Member(0, 0))));
    }
    private static RunReview create(RunReview.Outcome outcome, RunPhase phase, Map<UUID, RunReview.Member> members) {
        return new RunReview(UUID.randomUUID(), "saodg:ruins_01", "trial", outcome, phase, "test", 100, 0, 5, RunReview.Progress.unknown(), 2, members);
    }
    @Test void legacyRecoveryPreservesCountersAcceptedByTheExistingRunReader() {
        var members = Map.of(UUID.randomUUID(), new RunReview.Member(101, 2000));
        var review = new RunReview(UUID.randomUUID(), "saodg:ruins_01", "trial", RunReview.Outcome.ABORTED, RunPhase.EXPLORING,
                "server_restart", 100, 20000, 1, RunReview.Progress.unknown(), 1, members);
        assertEquals(20000, review.deaths());
        assertEquals(2000, review.members().values().iterator().next().actions());
    }
}
