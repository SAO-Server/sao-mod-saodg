package cn.saodg.domain.instance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class SlotAllocator {
    public static final int LEGACY_SLOTS = 4;
    public static final int CAPACITY = 10_000;

    public enum State { FREE, RESERVED, ACTIVE, CLEANING, QUARANTINED }
    public record Lease(int slot, UUID runId, State state) {
        public Lease {
            if (slot < 0 || slot >= CAPACITY || (state == State.FREE) != (runId == null)) {
                throw new IllegalArgumentException("invalid slot lease");
            }
        }
    }
    private final Map<Integer, Lease> slots = new LinkedHashMap<>();

    public SlotAllocator() { for (int i = 0; i < LEGACY_SLOTS; i++) { slots.put(i, new Lease(i, null, State.FREE)); } }
    public void restore(Lease lease) { slots.put(lease.slot(), lease); }
    public Lease lease(int slot) { return slots.get(slot); }
    public long freeCount() {
        return CAPACITY - slots.size() + slots.values().stream().filter(l -> l.state() == State.FREE).count();
    }
    /** Leave one full wave of starts and one replacement wave after a crash. */
    public boolean hasBackgroundCapacity(int maxConcurrent) { return freeCount() > 2L * maxConcurrent; }
    public Map<Integer, Lease> snapshot() { return Map.copyOf(slots); }

    public enum Availability { AVAILABLE, CONCURRENT_LIMIT, NO_FREE_SLOT, QUARANTINED }
    public Availability availability(int maxConcurrent) {
        long occupied = slots.values().stream().filter(l -> l.state() == State.ACTIVE || l.state() == State.RESERVED).count();
        if (occupied >= maxConcurrent) { return Availability.CONCURRENT_LIMIT; }
        if (freeCount() > 0) { return Availability.AVAILABLE; }
        return slots.values().stream().anyMatch(l -> l.state() == State.QUARANTINED) ? Availability.QUARANTINED : Availability.NO_FREE_SLOT;
    }

    public Lease reserve(UUID runId, int maxConcurrent) {
        if (slots.values().stream().anyMatch(l -> runId.equals(l.runId()))) {
            throw new IllegalStateException("run already owns a slot");
        }
        long occupied = slots.values().stream().filter(l -> l.state() == State.ACTIVE || l.state() == State.RESERVED).count();
        if (occupied >= maxConcurrent) { throw new IllegalStateException("concurrent capacity reached"); }
        for (Lease lease : slots.values()) {
            if (lease.state() == State.FREE) {
                Lease next = new Lease(lease.slot(), runId, State.RESERVED);
                slots.put(lease.slot(), next);
                return next;
            }
        }
        // The journal validates a contiguous prefix. Only materialize a new slot on demand.
        if (slots.size() < CAPACITY) {
            int slot = slots.size();
            Lease next = new Lease(slot, runId, State.RESERVED);
            if (slots.putIfAbsent(slot, next) == null) { return next; }
        }
        throw new IllegalStateException("no verified free slot");
    }

    public Lease transition(int slot, UUID owner, State next) {
        Lease current = slots.get(slot);
        if (current == null || owner == null || !owner.equals(current.runId())) {
            throw new SecurityException("slot ownership mismatch");
        }
        boolean valid = next == State.QUARANTINED || switch (current.state()) {
            case RESERVED -> next == State.ACTIVE || next == State.CLEANING;
            case ACTIVE -> next == State.CLEANING;
            case CLEANING -> next == State.FREE;
            default -> false;
        };
        if (!valid) { throw new IllegalStateException("invalid slot transition"); }
        Lease lease = new Lease(slot, next == State.FREE ? null : owner, next);
        slots.put(slot, lease);
        return lease;
    }
    /** Explicit admin retry still requires the full world preflight before FREE. */
    public Lease retryCleanup(int slot, UUID owner) {
        Lease current = slots.get(slot);
        if (current == null || current.state() != State.QUARANTINED || !owner.equals(current.runId())) { throw new IllegalStateException("slot is not this run's quarantine"); }
        Lease next = new Lease(slot, owner, State.CLEANING); slots.put(slot, next); return next;
    }
}
