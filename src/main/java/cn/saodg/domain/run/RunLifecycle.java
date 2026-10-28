package cn.saodg.domain.run;

import java.util.Objects;

/** Pure, immutable transition guard. The application owns persistence and side effects. */
public record RunLifecycle(RunPhase phase, long revision) {
    public enum Status { APPLIED, ALREADY_APPLIED, STALE_REVISION, INVALID_TRANSITION }

    public record Transition(Status status, RunLifecycle state) {}

    public RunLifecycle {
        Objects.requireNonNull(phase, "phase");
        if (revision < 0) {
            throw new IllegalArgumentException("revision must be non-negative");
        }
    }

    public static RunLifecycle lobby() {
        return new RunLifecycle(RunPhase.LOBBY, 0);
    }

    public Transition transition(long expectedRevision, RunPhase next) {
        Objects.requireNonNull(next, "next");
        if (expectedRevision != revision) {
            Status status = revision > 0 && expectedRevision == revision - 1 && next == phase
                    ? Status.ALREADY_APPLIED : Status.STALE_REVISION;
            return new Transition(status, this);
        }
        if (!phase.canTransitionTo(next)) {
            return new Transition(Status.INVALID_TRANSITION, this);
        }
        return new Transition(Status.APPLIED, new RunLifecycle(next, Math.incrementExact(revision)));
    }
}
