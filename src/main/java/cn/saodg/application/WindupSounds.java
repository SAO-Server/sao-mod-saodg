package cn.saodg.application;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps a crowded room readable by ear: windups that start together would stack into one alarm, so each room lets through
 * one of a kind at a time and only a few overall. Every windup is still drawn; only its sound can be left out.
 */
final class WindupSounds {
    static final int SAME_GAP = 8, WINDOW = 20, PER_WINDOW = 3;
    private record Room(UUID run, int room) {}
    private static final class Recent { final Map<Integer, Long> last = new HashMap<>(); final long[] played = new long[PER_WINDOW]; int next; { java.util.Arrays.fill(played, Long.MIN_VALUE / 2); } }
    private final Map<Room, Recent> rooms = new HashMap<>();

    boolean allow(UUID run, int room, int kind, long tick) {
        var recent = rooms.computeIfAbsent(new Room(run, room), ignored -> new Recent());
        if (tick - recent.last.getOrDefault(kind, Long.MIN_VALUE / 2) < SAME_GAP || tick - recent.played[recent.next] < WINDOW) { return false; }
        recent.last.put(kind, tick); recent.played[recent.next] = tick; recent.next = (recent.next + 1) % PER_WINDOW; return true;
    }
    void close(UUID run) { rooms.keySet().removeIf(room -> room.run().equals(run)); }
}
