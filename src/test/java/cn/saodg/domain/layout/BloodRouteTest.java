package cn.saodg.domain.layout;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BloodRouteTest {
    @Test void safeRoomGateIsAfterRestAreaAndUsesPreviousCombatClearKey() {
        var kinds = List.of(Layout.Kind.ENTRANCE, Layout.Kind.COMBAT, Layout.Kind.SAFE, Layout.Kind.COMBAT, Layout.Kind.OUTPOST, Layout.Kind.BOSS);
        var rooms = new ArrayList<Layout.PlacedRoom>(); var links = new ArrayList<Layout.Link>();
        for (int i = 0; i < kinds.size(); i++) {
            rooms.add(new Layout.PlacedRoom(i, "test:" + i, kinds.get(i), new Cell(i, 0), 0, new RoomShape(1, 1, Set.of(new Cell(0, 0))), List.of()));
            if (i > 0) { links.add(new Layout.Link(i - 1, "a", i, "b", kinds.get(i) == Layout.Kind.BOSS)); }
        }
        var route = BloodRoute.of(new Layout(1, "safe-exit", rooms, links));
        assertFalse(route.locked(1, Set.of()), "Combat-to-safe entrance must be free");
        assertTrue(route.locked(2, Set.of()), "Safe-to-next-room exit retains the gate");
        assertEquals(1, route.keySources().get(2));
        assertFalse(route.canOpen(2, Set.of(2), Set.of()), "Resting in a safe room cannot create a key");
        assertTrue(route.canOpen(2, Set.of(1), Set.of()), "The preceding combat clear pays for the safe exit");
        assertFalse(route.canOpen(2, Set.of(1), Set.of(2)), "The shifted door must still consume its key once");
    }
    private static Layout graph() {
        var kinds = List.of(Layout.Kind.ENTRANCE, Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.COMBAT, Layout.Kind.PUZZLE, Layout.Kind.OUTPOST, Layout.Kind.BOSS);
        var rooms = new ArrayList<Layout.PlacedRoom>();
        for (int i = 0; i < kinds.size(); i++) { rooms.add(new Layout.PlacedRoom(i, "test:" + i, kinds.get(i), new Cell(i, 0), 0, new RoomShape(1, 1, Set.of(new Cell(0, 0))), List.of())); }
        return new Layout(1, "graph-only", rooms, List.of(new Layout.Link(0, "a", 1, "b", false), new Layout.Link(1, "a", 2, "b", false),
                new Layout.Link(1, "c", 3, "d", false), new Layout.Link(3, "a", 4, "b", false), new Layout.Link(2, "a", 5, "b", false), new Layout.Link(5, "a", 6, "b", true)));
    }
    @Test void sideBranchesRemainAccessibleWhileOnlyMainRouteClearProofCreatesKeys() {
        var route = BloodRoute.of(graph()); assertEquals(List.of(0, 1, 2, 5), route.rooms());
        assertEquals(Map.of(1, 1, 4, 2), route.keySources());
        assertFalse(route.locked(0, Set.of())); assertFalse(route.locked(2, Set.of())); assertFalse(route.locked(3, Set.of()));
        assertEquals(0, route.keys(Set.of(3, 4), Set.of())); assertFalse(route.canOpen(1, Set.of(3, 4), Set.of()));
        assertTrue(route.canOpen(1, Set.of(1), Set.of())); assertEquals(1, route.keys(Set.of(1), Set.of()));
    }
    @Test void eachClearedRoomHasOneDoorUseAndBranchesAreNotRequiredForBloodReadiness() {
        var route = BloodRoute.of(graph()); var opened = new HashSet<Integer>(); var completed = Set.of(1, 2);
        assertTrue(route.ready(completed)); assertEquals(2, route.keys(completed, opened));
        assertTrue(route.canOpen(1, completed, opened)); opened.add(1);
        assertFalse(route.canOpen(1, completed, opened)); assertEquals(1, route.keys(completed, opened));
        assertTrue(route.locked(4, opened)); assertFalse(route.locked(1, opened));
        assertEquals(2, route.keys(completed, Set.of()), "A separate run must not share door consumption");
    }
}
