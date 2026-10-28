package cn.saodg.domain.exploration;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One team discovery. Reading alone never creates a participation proof or a reward. */
public final class SecretProgress {
    public enum Kind { CACHE, INSCRIPTION }
    public enum Result { FOUND, ALREADY_FOUND, NEED_CLUE, REJECTED }
    private final Kind kind;
    private final Set<UUID> members;
    private final Set<UUID> readers = new HashSet<>();
    private Set<UUID> contributors = Set.of();
    private boolean found;
    public SecretProgress(Kind kind, Set<UUID> members) {
        if (kind == null || members == null || members.isEmpty() || members.size() > 4 || members.stream().anyMatch(java.util.Objects::isNull)) { throw new IllegalArgumentException("invalid secret party"); }
        this.kind = kind; this.members = Set.copyOf(members);
    }
    /** Only the first decoder advances team readiness; later reads still display text but add no assist. */
    public boolean read(UUID actor) { return actor != null && !found && kind == Kind.INSCRIPTION && readers.isEmpty() && members.contains(actor) && readers.add(actor); }
    public boolean ready() { return kind == Kind.CACHE || !readers.isEmpty(); }
    public Result claim(UUID actor) {
        if (actor == null || !members.contains(actor)) { return Result.REJECTED; }
        if (found) { return Result.ALREADY_FOUND; }
        if (!ready()) { return Result.NEED_CLUE; }
        var participants = new HashSet<UUID>(); if (kind == Kind.INSCRIPTION) { participants.addAll(readers); } participants.add(actor);
        contributors = Set.copyOf(participants); found = true; return Result.FOUND;
    }
    public Set<UUID> contributors() { return contributors; }
}
