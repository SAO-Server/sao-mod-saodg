package cn.saodg.domain.exploration;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RoomEventTest {
    @Test void settingsFilterPoolAndRejectInvalidRewards() {
        var rules = new EnumMap<RoomEvent, EventSettings.Rule>(RoomEvent.class);
        for (var e : RoomEvent.values()) { if (e != RoomEvent.NONE) { rules.put(e, new EventSettings.Rule(e == RoomEvent.WHISPER, true, 25)); } }
        var policy = new EventSettings(100, 5, 30, rules);
        assertEquals(RoomEvent.WHISPER, policy.draw(1, 0, true, Map.of()));
        assertEquals(RoomEvent.NONE, policy.draw(1, 0, false, Map.of()));
        assertEquals(RoomEvent.NONE, new EventSettings(0, 5, 30, rules).draw(1, 0, true, Map.of()));
        assertEquals(RoomEvent.NONE, new EventSettings(100, 0, 30, rules).draw(1, 0, true, Map.of()));
        rules.put(RoomEvent.WHISPER, new EventSettings.Rule(false, false, 0));
        assertTrue(policy.rules().get(RoomEvent.WHISPER).enabled());
        assertThrows(IllegalArgumentException.class, () -> new EventSettings.Rule(true, true, -1));
    }

    @Test void adventuresAreOptionalUniqueAndRespectContext() {
        var rules = new EnumMap<RoomEvent, EventSettings.Rule>(RoomEvent.class);
        for (var e : RoomEvent.values()) { if (e != RoomEvent.NONE) { rules.put(e, new EventSettings.Rule(e.adventure(), true, 60)); } }
        var policy = new EventSettings(100, 36, 45, rules);
        assertEquals(14, policy.maximumEnemies());
        assertEquals(9, new EventSettings(100, 1, 45, rules).maximumEnemies());
        for (long seed = 0; seed < 100; seed++) {
            Map<Integer, RoomEvent> history = new HashMap<>();
            for (int room = 0; room < 15; room++) {
                var event = policy.draw(seed, room, false, history, e -> e != RoomEvent.LEGACY);
                assertNotEquals(RoomEvent.LEGACY, event);
                if (event != RoomEvent.NONE) {
                    assertFalse(history.containsValue(event));
                    assertFalse(policy.rules().get(event).required());
                }
                history.put(room, event);
                assertEquals(event, policy.draw(seed + 1, room, false, history, e -> false));
            }
            assertEquals(3, history.values().stream().filter(RoomEvent::adventure).count());
        }
        assertTrue(EventSettings.LEGACY.rules().entrySet().stream().filter(e -> e.getKey().adventure()).noneMatch(e -> e.getValue().enabled()));
    }

    @Test void lotteryIsRepeatableBoundedAndNeverHintsWithoutAnUnreadClue() {
        var seen = EnumSet.noneOf(RoomEvent.class);
        for (long seed = 0; seed < 200; seed++) {
            Map<Integer, RoomEvent> journal = new HashMap<>();
            for (int room = 0; room < 30; room++) {
                var result = RoomEvent.draw(seed, room, true, journal);
                assertEquals(result, RoomEvent.draw(seed, room, true, journal));
                journal.put(room, result); seen.add(result);
                assertEquals(result, RoomEvent.draw(seed + 1, room, false, journal), "Saved outcomes cannot reroll after a revisit");
            }
            assertTrue(journal.values().stream().filter(e -> e != RoomEvent.NONE).count() <= 3);
            assertNotEquals(RoomEvent.WHISPER, RoomEvent.draw(seed, 2, false, Map.of()));
        }
        assertEquals(EnumSet.of(RoomEvent.NONE, RoomEvent.FLEET, RoomEvent.GUARD, RoomEvent.WHISPER), seen);
        assertEquals(RoomEvent.NONE, RoomEvent.draw(1, 8, true, Map.of(0, RoomEvent.FLEET, 1, RoomEvent.GUARD, 3, RoomEvent.WHISPER)));
    }
}
