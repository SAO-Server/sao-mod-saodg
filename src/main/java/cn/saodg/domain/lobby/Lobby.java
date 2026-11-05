package cn.saodg.domain.lobby;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Configuration revision is shared by all confirmations; confirming does not bump it. */
public record Lobby(UUID id, UUID owner, Selection selection, List<UUID> members,
                    Set<UUID> ready, long revision) {
    public record Selection(String dungeonId, String difficulty, String contentVersion) {
        public Selection {
            if (dungeonId == null || !dungeonId.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) {
                throw new IllegalArgumentException("invalid dungeon resource id");
            }
            if (difficulty == null || difficulty.isBlank() || contentVersion == null || contentVersion.isBlank()) {
                throw new IllegalArgumentException("difficulty and content version are required");
            }
        }
    }

    public record Roster(UUID lobbyId, long revision, Selection selection, List<UUID> members) {
        public Roster {
            Objects.requireNonNull(lobbyId, "lobbyId");
            Objects.requireNonNull(selection, "selection");
            members = List.copyOf(members);
            if (revision < 0 || members.isEmpty() || members.size() > 4
                    || new HashSet<>(members).size() != members.size()) {
                throw new IllegalArgumentException("invalid frozen roster");
            }
        }
    }

    public Lobby {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(selection, "selection");
        members = List.copyOf(members);
        ready = Set.copyOf(ready);
        if (revision < 0 || members.isEmpty() || members.size() > 4 || !members.contains(owner)
                || new HashSet<>(members).size() != members.size() || !members.containsAll(ready)) {
            throw new IllegalArgumentException("invalid lobby roster/revision");
        }
    }

    public static Lobby create(UUID id, UUID owner, Selection selection) {
        return new Lobby(id, owner, selection, List.of(owner), Set.of(), 0);
    }

    public Lobby configure(UUID actor, long expectedRevision, Selection next, List<UUID> nextMembers) {
        requireOwner(actor);
        requireRevision(expectedRevision);
        if (selection.equals(next) && members.equals(nextMembers)) {
            return this;
        }
        return new Lobby(id, owner, next, nextMembers, Set.of(), Math.incrementExact(revision));
    }

    public Lobby confirm(UUID actor, long expectedRevision) {
        requireRevision(expectedRevision);
        if (!members.contains(actor)) {
            throw new SecurityException("only selected members may confirm");
        }
        Set<UUID> confirmed = new HashSet<>(ready);
        confirmed.add(actor);
        return new Lobby(id, owner, selection, members, confirmed, revision);
    }

    /** Readiness is personal: withdrawing it leaves configuration and other confirmations intact. */
    public Lobby unconfirm(UUID actor, long expectedRevision) {
        requireRevision(expectedRevision);
        if (!members.contains(actor)) { throw new SecurityException("only selected members may withdraw readiness"); }
        if (!ready.contains(actor)) { return this; }
        Set<UUID> confirmed = new HashSet<>(ready);
        confirmed.remove(actor);
        return new Lobby(id, owner, selection, members, confirmed, revision);
    }

    /** Snapshot only; a future application service must atomically consume the lobby once. */
    public Roster freeze(UUID actor, long expectedRevision) {
        requireOwner(actor);
        requireRevision(expectedRevision);
        if (!ready.containsAll(members)) {
            throw new IllegalStateException("all members must confirm");
        }
        return new Roster(id, revision, selection, members);
    }

    private void requireOwner(UUID actor) {
        if (!owner.equals(actor)) {
            throw new SecurityException("only the lobby creator may configure/start");
        }
    }

    private void requireRevision(long expectedRevision) {
        if (expectedRevision != revision) {
            throw new IllegalStateException("stale lobby revision");
        }
    }
}
