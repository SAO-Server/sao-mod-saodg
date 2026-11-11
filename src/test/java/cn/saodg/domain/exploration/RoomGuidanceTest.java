package cn.saodg.domain.exploration;

import cn.saodg.domain.layout.Layout;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RoomGuidanceTest {
    @Test void roomGuidanceIsLimitedToTheSpawnDoorAndPuzzleRooms() {
        assertTrue(RoomGuidance.hasRoomGuide(Layout.Kind.ENTRANCE));
        assertTrue(RoomGuidance.hasRoomGuide(Layout.Kind.PUZZLE));
        for (var kind : new Layout.Kind[]{Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.SAFE, Layout.Kind.OUTPOST, Layout.Kind.BOSS}) {
            assertFalse(RoomGuidance.hasRoomGuide(kind), kind.name());
        }
    }
    @Test void activeRoomsExplainTheirOwnMechanics() {
        for (var kind : Layout.Kind.values()) { assertFalse(RoomGuidance.next(kind, false, false, false, false).isBlank()); }
        assertEquals("saodg.room.guide.elite", RoomGuidance.next(Layout.Kind.ELITE, false, false, false, false));
        assertEquals("saodg.room.guide.math", RoomGuidance.next(Layout.Kind.PUZZLE, false, false, false, true));
    }
    @Test void progressChangesNextActionWithoutPrematureBossTravel() {
        assertEquals("saodg.room.guide.cleared", RoomGuidance.next(Layout.Kind.COMBAT, true, false, false, false));
        assertEquals("saodg.room.guide.portal", RoomGuidance.next(Layout.Kind.OUTPOST, true, false, true, false));
        assertNotEquals("saodg.room.guide.portal", RoomGuidance.next(Layout.Kind.OUTPOST, false, false, true, false));
        assertEquals("saodg.room.guide.event", RoomGuidance.next(Layout.Kind.OUTPOST, false, true, true, false));
    }
}
