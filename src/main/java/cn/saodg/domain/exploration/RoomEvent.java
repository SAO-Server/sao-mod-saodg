package cn.saodg.domain.exploration;

import java.util.Map;
import java.util.SplittableRandom;

/** Stable room lottery. NONE is also journaled so a revisit cannot reroll. */
public enum RoomEvent {
    NONE, FLEET, GUARD, WHISPER, HUNTER, RELIC, LEGACY, GARRISON;

    public boolean adventure() { return ordinal() >= HUNTER.ordinal(); }

    public static RoomEvent draw(long seed, int room, boolean hasUnreadClue, Map<Integer, RoomEvent> history) {
        if (history.containsKey(room)) { return history.get(room); }
        if (history.values().stream().filter(event -> event != NONE).count() >= 3) { return NONE; }
        var random = new SplittableRandom(seed ^ 0x732A9F1D4B8C6E05L ^ room * 0x9E3779B97F4A7C15L);
        if (random.nextInt(100) >= 35) { return NONE; }
        return values()[1 + random.nextInt(hasUnreadClue ? 3 : 2)];
    }
}
