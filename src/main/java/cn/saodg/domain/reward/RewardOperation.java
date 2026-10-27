package cn.saodg.domain.reward;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record RewardOperation(UUID id, UUID runId, UUID playerId, Kind kind, Map<String, RewardPayload> choices,
                              State state, String selected, long revision, String transactionPort) {
    public enum Kind { BASE, CHEST }
    public enum State { OFFERED, INTENT, APPLIED_UNCONFIRMED, CONFIRMED, QUARANTINED }
    public RewardOperation {
        Objects.requireNonNull(id); Objects.requireNonNull(runId); Objects.requireNonNull(playerId); Objects.requireNonNull(kind); Objects.requireNonNull(state);
        choices = Map.copyOf(choices);
        if (transactionPort == null || !transactionPort.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) { throw new IllegalArgumentException("invalid reward transaction owner"); }
        if (choices.isEmpty() || choices.size() > 8 || revision < 0 || selected == null
                || choices.entrySet().stream().anyMatch(e -> !e.getKey().equals(e.getValue().choice()))
                || (state == State.OFFERED ? !selected.isEmpty() : !choices.containsKey(selected))) {
            throw new IllegalArgumentException("invalid reward operation");
        }
    }
    public RewardOperation(UUID id, UUID runId, UUID playerId, Kind kind, Map<String, RewardPayload> choices, State state, String selected, long revision) {
        this(id, runId, playerId, kind, choices, state, selected, revision, "saodg:native");
    }
    public RewardPayload payload() {
        if (selected.isEmpty()) { throw new IllegalStateException("no fixed selection"); }
        return choices.get(selected);
    }
    public RewardOperation select(String choice, long expectedRevision) {
        if (!choices.containsKey(choice)) { throw new IllegalArgumentException("unknown reward choice"); }
        if (state != State.OFFERED) {
            if (!selected.equals(choice)) { throw new IllegalStateException("reward selection conflict"); }
            return this;
        }
        if (revision != expectedRevision) { throw new IllegalStateException("stale reward revision"); }
        return new RewardOperation(id, runId, playerId, kind, choices, State.INTENT, choice, Math.incrementExact(revision), transactionPort);
    }
    public RewardOperation advance(State next) {
        boolean allowed = next == State.QUARANTINED || (state == State.INTENT && next == State.APPLIED_UNCONFIRMED)
                || ((state == State.INTENT || state == State.APPLIED_UNCONFIRMED) && next == State.CONFIRMED);
        if (!allowed || selected.isEmpty()) { throw new IllegalStateException("invalid reward state transition"); }
        return new RewardOperation(id, runId, playerId, kind, choices, next, selected, Math.incrementExact(revision), transactionPort);
    }
}
