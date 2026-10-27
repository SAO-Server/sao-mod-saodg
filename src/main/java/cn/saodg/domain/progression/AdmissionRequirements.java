package cn.saodg.domain.progression;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/** Configurable prerequisites; the engine contains no hard-coded floor or quest progression. */
public record AdmissionRequirements(int minimumLevel, List<Clear> clears) {
    public record Route(String dungeon, String difficulty) {
        public Route {
            if (dungeon == null || dungeon.length() > 256 || !dungeon.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")
                    || difficulty == null || !difficulty.matches("[a-z0-9_]{1,32}")) { throw new IllegalArgumentException("invalid progression route"); }
        }
    }
    public record Clear(Route route, int count) {
        public Clear { if (route == null || count < 1 || count > 10000) { throw new IllegalArgumentException("invalid clear prerequisite"); } }
    }
    public enum Failure { NONE, LEVEL, CLEARS }
    public AdmissionRequirements {
        clears = List.copyOf(clears);
        if (minimumLevel < 1 || minimumLevel > DungeonLevel.MAX_LEVEL || clears.size() > 8
                || clears.stream().map(Clear::route).distinct().count() != clears.size()) { throw new IllegalArgumentException("invalid admission prerequisites"); }
    }
    public static AdmissionRequirements open() { return new AdmissionRequirements(1, List.of()); }
    public Failure check(int level, ToIntFunction<Route> completed) {
        if (level < minimumLevel) { return Failure.LEVEL; }
        return clears.stream().anyMatch(clear -> completed.applyAsInt(clear.route()) < clear.count()) ? Failure.CLEARS : Failure.NONE;
    }
    public static void validateGraph(Map<Route, AdmissionRequirements> rules) {
        if (rules.isEmpty() || rules.size() > 256) { throw new IllegalArgumentException("invalid progression route count"); }
        Set<Route> visited = new HashSet<>(), visiting = new HashSet<>();
        for (Route route : rules.keySet()) { visit(route, rules, visited, visiting); }
        if (rules.values().stream().noneMatch(rule -> rule.minimumLevel == 1 && rule.clears.isEmpty())) {
            throw new IllegalArgumentException("progression has no entry difficulty");
        }
    }
    private static void visit(Route route, Map<Route, AdmissionRequirements> rules, Set<Route> visited, Set<Route> visiting) {
        if (visited.contains(route)) { return; }
        var rule = rules.get(route);
        if (rule == null) { throw new IllegalArgumentException("missing progression prerequisite: " + route); }
        if (!visiting.add(route)) { throw new IllegalArgumentException("cyclic progression prerequisite: " + route); }
        for (Clear clear : rule.clears) { visit(clear.route, rules, visited, visiting); }
        visiting.remove(route); visited.add(route);
    }
}
