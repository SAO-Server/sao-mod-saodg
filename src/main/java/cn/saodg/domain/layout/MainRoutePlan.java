package cn.saodg.domain.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;

/** Plans the blood spine before templates/branches are fitted; no placement or world access. */
record MainRoutePlan(List<Layout.Kind> order, List<Cell> cells, Cell bossCell) {
    int bloodIndex() { return cells.size() - 1; }

    static MainRoutePlan create(List<Layout.Kind> sequence, Random random) {
        var remaining = new EnumMap<Layout.Kind, Integer>(Layout.Kind.class);
        sequence.forEach(kind -> remaining.merge(kind, 1, Integer::sum));
        if (remaining.getOrDefault(Layout.Kind.COMBAT, 0) == 0 || remaining.getOrDefault(Layout.Kind.OUTPOST, 0) != 1) { return null; }
        var main = new ArrayList<Layout.Kind>(); main.add(Layout.Kind.ENTRANCE);
        int combat = remaining.get(Layout.Kind.COMBAT), mainCombat = Math.min(combat, Math.max(2, combat / 2 + 1));
        for (int i = 0; i < mainCombat; i++) { main.add(Layout.Kind.COMBAT); }
        if (remaining.getOrDefault(Layout.Kind.ELITE, 0) > 0) { main.add(Layout.Kind.ELITE); }
        if (remaining.getOrDefault(Layout.Kind.SAFE, 0) > 0) { main.add(1 + (main.size() - 1) / 2, Layout.Kind.SAFE); }
        main.add(Layout.Kind.OUTPOST);
        var path = new ArrayList<Cell>(); path.add(LayoutGenerator.ENTRANCE_ORIGIN);
        int[] budget = {4000};
        if (!extend(path, main.size(), random, budget, null, 0, 0)) { return null; }
        var bossOptions = adjacent(path.get(path.size() - 1)).stream().filter(cell -> freeEnd(cell, path)).toList();
        if (bossOptions.isEmpty()) { return null; }
        Cell boss = bossOptions.get(random.nextInt(bossOptions.size()));
        var order = new ArrayList<>(main); main.forEach(kind -> remaining.compute(kind, (ignored, value) -> value - 1));
        for (var kind : sequence) {
            if (kind == Layout.Kind.BOSS) { continue; }
            if (remaining.getOrDefault(kind, 0) > 0) { order.add(kind); remaining.compute(kind, (ignored, value) -> value - 1); }
        }
        order.add(Layout.Kind.BOSS); return new MainRoutePlan(List.copyOf(order), List.copyOf(path), boss);
    }
    private static boolean extend(ArrayList<Cell> path, int length, Random random, int[] budget, Facing previous, int turns, int straight) {
        if (--budget[0] < 0) { return false; }
        var last = path.get(path.size() - 1);
        if (path.size() == length) {
            int required = Math.min(4, length - 1);
            return last.z() <= LayoutGenerator.ENTRANCE_ORIGIN.z() - required
                    && distance(last, LayoutGenerator.ENTRANCE_ORIGIN) >= required
                    && adjacent(last).stream().anyMatch(cell -> freeEnd(cell, path));
        }
        var directions = new ArrayList<>(List.of(Facing.values())); Collections.shuffle(directions, random);
        if (path.size() == 1) { directions = new ArrayList<>(List.of(Facing.NORTH)); }
        for (var direction : directions) {
            int nextTurns = turns + (previous != null && previous != direction ? 1 : 0); if (nextTurns > 3) { continue; }
            int nextStraight = previous == direction ? straight + 1 : 1;
            if (nextStraight > (length <= 4 ? 3 : 2)) { continue; }
            var next = last.add(direction.dx, direction.dz);
            if (!inside(next) || path.contains(next)) { continue; }
            if (path.stream().anyMatch(cell -> !cell.equals(last) && distance(cell, next) == 1)) { continue; }
            path.add(next);
            if (extend(path, length, random, budget, direction, nextTurns, nextStraight)) { return true; }
            path.remove(path.size() - 1);
        }
        return false;
    }
    private static boolean freeEnd(Cell cell, List<Cell> path) {
        return inside(cell) && !path.contains(cell)
                && path.stream().filter(existing -> distance(existing, cell) == 1).count() == 1;
    }
    private static List<Cell> adjacent(Cell cell) { return java.util.Arrays.stream(Facing.values()).map(facing -> cell.add(facing.dx, facing.dz)).toList(); }
    private static boolean inside(Cell cell) { return cell.x() >= 0 && cell.z() >= 0 && cell.x() < 6 && cell.z() < 6; }
    private static int distance(Cell a, Cell b) { return Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z()); }
}
