package cn.saodg.domain.encounter;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Only the application may supply final death evidence; disappearance is never a kill. */
public final class EncounterProgress {
    public enum State { PREPARING, ACTIVE, BETWEEN_WAVES, COMPLETED, REPAIR_REQUIRED }
    private final UUID id;
    private final int waves;
    private final Set<UUID> required = new HashSet<>();
    private final Set<UUID> confirmed = new HashSet<>();
    private final Set<UUID> registered = new HashSet<>();
    private State state = State.PREPARING;
    private int wave;

    public EncounterProgress(UUID id, int waves) {
        if (id == null || waves < 1 || waves > 16) { throw new IllegalArgumentException("invalid encounter"); }
        this.id = id; this.waves = waves;
    }
    public UUID id() { return id; }
    public State state() { return state; }
    public int wave() { return wave; }
    public int totalWaves() { return waves; }
    public Set<UUID> required() { return Set.copyOf(required); }
    public Set<UUID> confirmed() { return Set.copyOf(confirmed); }

    public void beginWave(Set<UUID> entities) {
        if ((state != State.PREPARING && state != State.BETWEEN_WAVES) || entities.isEmpty() || entities.size() > 64
                || entities.stream().anyMatch(registered::contains)) { throw new IllegalStateException("invalid wave registration"); }
        required.clear(); confirmed.clear(); required.addAll(entities); wave++; state = State.ACTIVE;
        registered.addAll(entities);
    }
    public boolean confirmDeath(UUID encounter, UUID entity, boolean eventCanceled, boolean finalDead) {
        if (!id.equals(encounter) || state != State.ACTIVE || eventCanceled || !finalDead || !required.contains(entity)
                || !confirmed.add(entity)) { return false; }
        if (confirmed.size() == required.size()) { state = wave == waves ? State.COMPLETED : State.BETWEEN_WAVES; }
        return true;
    }
    public void missing(UUID entity) {
        if (state == State.ACTIVE && required.contains(entity) && !confirmed.contains(entity)) { state = State.REPAIR_REQUIRED; }
    }
}
