package cn.saodg.domain.exploration;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One team discovery. Clues are optional hints and never gate the cache or create participation. */
public final class SecretProgress {
    /** INSCRIPTION was retired in 6.3-beta; legacy content is normalized to CACHE during loading. */
    public enum Kind { CACHE }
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
    /** Reading is deliberately inert after inscriptions are retired. */
    public boolean read(UUID actor) { return false; }
    public boolean ready() { return true; }
    public Result claim(UUID actor) {
        if (actor == null || !members.contains(actor)) { return Result.REJECTED; }
        if (found) { return Result.ALREADY_FOUND; }
        if (!ready()) { return Result.NEED_CLUE; }
        var participants = new HashSet<UUID>(); participants.add(actor);
        contributors = Set.copyOf(participants); found = true; return Result.FOUND;
    }
    public Set<UUID> contributors() { return contributors; }
}
