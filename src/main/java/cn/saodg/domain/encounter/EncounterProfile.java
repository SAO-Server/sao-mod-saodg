package cn.saodg.domain.encounter;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** Immutable JSON combat policy, frozen with a run. Zero health/attack retains authored/native values. */
public record EncounterProfile(double density, double healthPerRoom, double attackPerRoom,
                               Map<String, Stats> roles, Map<String, Stats> entities, Map<Integer, Stats> floors, List<Entry> roster) {
    public record Stats(double health, double attack, double armor, double speed, double knockbackResistance) {
        public Stats {
            check(health, 0, 100000); check(attack, 0, 1000); check(armor, 0, 30);
            check(speed, .05, .6); check(knockbackResistance, 0, 1);
        }
    }
    public record Entry(String entity, int weight) {
        public Entry {
            if (!"AUTO".equals(entity) && !nativeRosterEntity(entity) && !RoomEnemyRoster.CONSTRUCTS.contains(entity) && !RoomEnemyRoster.LARGE.contains(entity) && !RoomEnemyRoster.SUPPORT.contains(entity)
                    && !RoomEnemyRoster.VANILLA.contains(entity)) { throw new IllegalArgumentException("unsupported roster entity: " + entity); }
            if (weight < 1 || weight > 10000) { throw new IllegalArgumentException("invalid roster weight"); }
        }
    }
    public static final EncounterProfile LEGACY = new EncounterProfile(1, 0, 0, Map.of(), Map.of(), Map.of(), List.of());
    public EncounterProfile {
        check(density, .1, 4); check(healthPerRoom, 0, .2); check(attackPerRoom, 0, .2);
        roles = Map.copyOf(roles); entities = Map.copyOf(entities); floors = Map.copyOf(floors); roster = List.copyOf(roster);
        if (!java.util.Set.of("ordinary", "elite", "outpost", "miniboss", "boss", "guard").containsAll(roles.keySet())
                || entities.keySet().stream().anyMatch(id -> !nativeRosterEntity(id) && !RoomEnemyRoster.CONSTRUCTS.contains(id) && !RoomEnemyRoster.LARGE.contains(id) && !RoomEnemyRoster.SUPPORT.contains(id) && !RoomEnemyRoster.VANILLA.contains(id))
                || floors.keySet().stream().anyMatch(i -> i < 1 || i > 30) || roster.size() > 64) {
            throw new IllegalArgumentException("invalid encounter profile roles/floors/roster");
        }
    }
    private static boolean nativeRosterEntity(String id) {
        return NativeEncounterIds.ORDINARY.contains(id) || NativeEncounterIds.MINIBOSSES.contains(id);
    }
    /** Native availability is frozen by admission; unverified factories never enter this draw. */
    public String select(Random random, boolean support, boolean nativeEntities, boolean miniboss) {
        if (!nativeEntities) { return draw(random, support, entry -> !nativeRosterEntity(entry.entity())); }
        var allowed = miniboss ? NativeEncounterIds.MINIBOSSES : NativeEncounterIds.ORDINARY;
        return draw(random, support, entry -> allowed.contains(entry.entity()));
    }
    private static void check(double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) { throw new IllegalArgumentException("combat value outside bounds"); }
    }
    public Stats stats(String role, int room, String entity) {
        if (floors.containsKey(room + 1)) { return floors.get(room + 1); }
        return role.equals("boss") || role.equals("miniboss") || role.equals("guard") ? roles.get(role) : entities.getOrDefault(entity, roles.get(role));
    }
    public double healthGrowth(int room) { return 1 + Math.min(29, Math.max(0, room)) * healthPerRoom; }
    public double attackGrowth(int room) { return 1 + Math.min(29, Math.max(0, room)) * attackPerRoom; }
    public String select(Random random, boolean support) {
        return draw(random, support, entry -> !nativeRosterEntity(entry.entity()));
    }
    private String draw(Random random, boolean support, java.util.function.Predicate<Entry> allowed) {
        var entries = roster.stream().filter(allowed).filter(e -> support || !RoomEnemyRoster.SUPPORT.contains(e.entity())).toList();
        int total = entries.stream().mapToInt(Entry::weight).sum();
        if (total == 0) { return ""; }
        int draw = random.nextInt(total);
        for (var entry : entries) { draw -= entry.weight(); if (draw < 0) { return entry.entity(); } }
        throw new IllegalStateException("empty roster");
    }
}
