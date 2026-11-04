package cn.saodg.domain.exploration;

import java.util.*;

/** Frozen admission-time event rules. */
public record EventSettings(int chance, int maximum, int seconds, Map<RoomEvent, Rule> rules) {
    public record Rule(boolean enabled, boolean required, int experience) {
        public Rule { if (experience < 0 || experience > 100000) { throw new IllegalArgumentException("invalid event experience"); } }
    }
    public static final EventSettings LEGACY = new EventSettings(35, 3, 45, Map.of(
            RoomEvent.FLEET, new Rule(true, false, 0), RoomEvent.GUARD, new Rule(true, false, 0), RoomEvent.WHISPER, new Rule(true, false, 0)));
    public EventSettings {
        rules = Map.copyOf(rules);
        if (chance < 0 || chance > 100 || maximum < 0 || maximum > 36 || seconds < 1 || seconds > 600
                || !rules.keySet().equals(Set.of(RoomEvent.FLEET, RoomEvent.GUARD, RoomEvent.WHISPER))) { throw new IllegalArgumentException("invalid event settings"); }
    }
    public RoomEvent draw(long seed, int room, boolean clue, Map<Integer, RoomEvent> history) {
        if (history.containsKey(room)) { return history.get(room); }
        if (history.values().stream().filter(e -> e != RoomEvent.NONE).count() >= maximum) { return RoomEvent.NONE; }
        var pool = Arrays.stream(RoomEvent.values()).filter(e -> e != RoomEvent.NONE && rules.get(e).enabled() && (clue || e != RoomEvent.WHISPER)).toList();
        var random = new SplittableRandom(seed ^ 0x732A9F1D4B8C6E05L ^ room * 0x9E3779B97F4A7C15L);
        if (pool.isEmpty() || random.nextInt(100) >= chance) { return RoomEvent.NONE; }
        return pool.get(random.nextInt(pool.size()));
    }
}
