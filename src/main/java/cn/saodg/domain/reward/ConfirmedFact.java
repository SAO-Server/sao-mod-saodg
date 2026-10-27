package cn.saodg.domain.reward;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record ConfirmedFact(UUID id, String type, UUID runId, UUID playerId, Map<String, String> data, boolean acknowledged, int attempts) {
    public ConfirmedFact {
        Objects.requireNonNull(id); Objects.requireNonNull(runId); Objects.requireNonNull(playerId);
        data = Map.copyOf(data);
        if (type == null || !type.matches("saodg:[a-z_]+") || attempts < 0 || data.size() > 32) { throw new IllegalArgumentException("invalid confirmed fact"); }
    }
    public ConfirmedFact attempted(boolean ack) { return new ConfirmedFact(id, type, runId, playerId, data, ack, Math.incrementExact(attempts)); }
}
