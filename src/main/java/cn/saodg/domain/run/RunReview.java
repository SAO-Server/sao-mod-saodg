package cn.saodg.domain.run;

import java.util.Map;
import java.util.UUID;

/** Non-success review only. It contains no grade, asset plan or progression certificate. */
public record RunReview(UUID id, String dungeon, String difficulty, Outcome outcome, RunPhase phase, String reason,
                        long elapsed, int deaths, long sequence, Progress progress, int participationVersion, Map<UUID, Member> members) {
    public enum Outcome { FAILED, ABORTED, WITHDRAWN }
    public record Member(long present, int actions) {
        public Member { if (present < 0 || actions < 0) { throw new IllegalArgumentException("invalid review participation"); } }
    }
    public record Progress(boolean known, int combat, int combatTotal, int puzzles, int puzzleTotal, int secrets, int secretTotal, int discovered, int rooms) {
        public Progress {
            if (combat < 0 || combatTotal < combat || combatTotal > 36 || puzzles < 0 || puzzleTotal < puzzles || puzzleTotal > 36
                    || secrets < 0 || secretTotal < secrets || secretTotal > 1152 || discovered < 0 || rooms < discovered || rooms > 36
                    || !known && (combat != 0 || combatTotal != 0 || puzzles != 0 || puzzleTotal != 0 || secrets != 0 || secretTotal != 0 || discovered != 0 || rooms != 0)) {
                throw new IllegalArgumentException("invalid review progress");
            }
        }
        public static Progress unknown() { return new Progress(false, 0, 0, 0, 0, 0, 0, 0, 0); }
    }
    public RunReview {
        if (id == null || dungeon == null || !dungeon.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+") || difficulty == null
                || !java.util.Set.of("trial", "standard", "elite", "extreme").contains(difficulty) || outcome == null || phase == null
                || reason == null || reason.length() > 512 || elapsed < 0 || deaths < 0 || sequence < 0 || progress == null
                || participationVersion < 1 || participationVersion > 2 || members == null || members.isEmpty() || members.size() > 4
                || members.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getValue() == null || participationVersion == 2 && entry.getValue().present() > elapsed)
                || outcome == Outcome.FAILED && !phase.isCombatTimed()) { throw new IllegalArgumentException("invalid run review"); }
        members = Map.copyOf(members);
    }
}
