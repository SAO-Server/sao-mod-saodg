package cn.saodg.domain.lobby;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LobbyTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final Lobby.Selection trial = new Lobby.Selection("saodg:ruins_01", "trial", "v1");

    private Lobby lobby() {
        return Lobby.create(UUID.randomUUID(), owner, trial);
    }

    @Test
    void soloCanConfirmAndFreeze() {
        Lobby ready = lobby().confirm(owner, 0);
        assertEquals(List.of(owner), ready.freeze(owner, 0).members());
        assertEquals(0, ready.revision());
    }

    @Test
    void changingMembersInvalidatesEveryConfirmation() {
        Lobby changed = lobby().confirm(owner, 0).configure(owner, 0, trial, List.of(owner, member));
        assertEquals(1, changed.revision());
        assertTrue(changed.ready().isEmpty());
        assertThrows(IllegalStateException.class, () -> changed.confirm(member, 0));
        assertThrows(IllegalStateException.class, () -> changed.freeze(owner, 1));
    }

    @Test
    void changingDifficultyOrContentVersionInvalidatesConfirmation() {
        for (Lobby.Selection selection : List.of(
                new Lobby.Selection("saodg:ruins_01", "standard", "v1"),
                new Lobby.Selection("saodg:ruins_01", "trial", "v2"))) {
            Lobby changed = lobby().confirm(owner, 0).configure(owner, 0, selection, List.of(owner));
            assertTrue(changed.ready().isEmpty());
            assertEquals(1, changed.revision());
        }
    }

    @Test
    void configurationNoopPreservesConfirmation() {
        Lobby ready = lobby().confirm(owner, 0);
        assertSame(ready, ready.configure(owner, 0, trial, List.of(owner)));
        assertEquals(Set.of(owner), ready.confirm(owner, 0).ready());
    }

    @Test
    void onlyCreatorCanConfigureOrFreeze() {
        Lobby party = lobby().configure(owner, 0, trial, List.of(owner, member))
                .confirm(owner, 1).confirm(member, 1);
        assertThrows(SecurityException.class, () -> party.configure(member, 1, trial, List.of(owner)));
        assertThrows(SecurityException.class, () -> party.freeze(member, 1));
        assertThrows(SecurityException.class, () -> party.confirm(UUID.randomUUID(), 1));
        assertEquals(List.of(owner, member), party.freeze(owner, 1).members());
    }

    @Test
    void rejectsInvalidRosters() {
        Lobby lobby = lobby();
        for (List<UUID> invalid : List.of(List.<UUID>of(), List.of(member), List.of(owner, owner),
                List.of(owner, member, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))) {
            assertThrows(IllegalArgumentException.class, () -> lobby.configure(owner, 0, trial, invalid));
        }
    }

    @Test
    void snapshotsDefensivelyCopyMembership() {
        ArrayList<UUID> members = new ArrayList<>(List.of(owner, member));
        Lobby party = lobby().configure(owner, 0, trial, members).confirm(owner, 1).confirm(member, 1);
        Lobby.Roster frozen = party.freeze(owner, 1);
        members.clear();
        assertEquals(2, party.members().size());
        assertEquals(2, frozen.members().size());
        assertThrows(UnsupportedOperationException.class, () -> frozen.members().clear());
        assertThrows(UnsupportedOperationException.class, () -> party.ready().clear());
    }

    @Test void withdrawingBlocksDepartureWithoutChangingAnyoneElsesConfirmation() {
        var party = lobby().configure(owner, 0, trial, List.of(owner, member)).confirm(owner, 1).confirm(member, 1);
        var waiting = party.unconfirm(member, 1);
        assertEquals(Set.of(owner), waiting.ready());
        assertEquals(party.members(), waiting.members());
        assertEquals(party.selection(), waiting.selection());
        assertEquals(party.revision(), waiting.revision());
        assertThrows(IllegalStateException.class, () -> waiting.freeze(owner, 1));
        assertSame(waiting, waiting.unconfirm(member, 1));
        assertEquals(party.freeze(owner, 1), waiting.confirm(member, 1).freeze(owner, 1));
    }

    @Test void withdrawalsCannotTargetAnotherRosterOrUseAnOldConfiguration() {
        var party = lobby().configure(owner, 0, trial, List.of(owner, member)).confirm(owner, 1).confirm(member, 1);
        assertThrows(SecurityException.class, () -> party.unconfirm(UUID.randomUUID(), 1));
        assertThrows(IllegalStateException.class, () -> party.unconfirm(member, 0));
        assertEquals(Set.of(owner, member), party.ready());
    }
}
