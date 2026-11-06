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
        var expanded = new EnumMap<RoomEvent, Rule>(RoomEvent.class);
        expanded.putAll(rules);
        for (var event : RoomEvent.values()) {
            if (event.adventure()) {
                var rule = expanded.getOrDefault(event, new Rule(false, false, 0));
                expanded.put(event, new Rule(rule.enabled(), false, rule.experience()));
            }
        }
        rules = Map.copyOf(expanded);
        if (chance < 0 || chance > 100 || maximum < 0 || maximum > 36 || seconds < 1 || seconds > 600
                || !rules.keySet().equals(EnumSet.complementOf(EnumSet.of(RoomEvent.NONE)))) { throw new IllegalArgumentException("invalid event settings"); }
    }
    /** Worst-case optional enemies, reserved alongside the authored roster before admission. */
    public int maximumEnemies() {
        return rules.entrySet().stream().filter(e -> e.getValue().enabled()).mapToInt(e -> switch (e.getKey()) {
            case HUNTER -> 1; case RELIC -> 4; case GARRISON -> 9; default -> 0;
        }).boxed().sorted(Comparator.reverseOrder()).limit(maximum).mapToInt(Integer::intValue).sum();
    }
    public RoomEvent draw(long seed, int room, boolean clue, Map<Integer, RoomEvent> history) {
        return draw(seed, room, clue, history, e -> true);
    }
    public RoomEvent draw(long seed, int room, boolean clue, Map<Integer, RoomEvent> history, java.util.function.Predicate<RoomEvent> eligible) {
        if (history.containsKey(room)) { return history.get(room); }
        if (history.values().stream().filter(e -> e != RoomEvent.NONE).count() >= maximum) { return RoomEvent.NONE; }
        var pool = Arrays.stream(RoomEvent.values()).filter(e -> e != RoomEvent.NONE && rules.get(e).enabled() && eligible.test(e) && (!e.adventure() || !history.containsValue(e)) && (clue || e != RoomEvent.WHISPER)).toList();
        var random = new SplittableRandom(seed ^ 0x732A9F1D4B8C6E05L ^ room * 0x9E3779B97F4A7C15L);
        if (pool.isEmpty() || random.nextInt(100) >= chance) { return RoomEvent.NONE; }
        return pool.get(random.nextInt(pool.size()));
    }
}
