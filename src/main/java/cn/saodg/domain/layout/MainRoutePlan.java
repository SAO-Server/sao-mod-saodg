package cn.saodg.domain.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;

/** Plans the blood spine before templates/branches are fitted; no placement or world access. */
record MainRoutePlan(List<Layout.Kind> order, List<Cell> cells) {
    private static final Facing[] FACINGS = Facing.values();

    int bloodIndex() { return cells.size() - 1; }

    static MainRoutePlan create(List<Layout.Kind> sequence, Random random) {
        return create(sequence, random, (kinds, path) -> true);
    }
    static MainRoutePlan create(List<Layout.Kind> sequence, Random random,
                                java.util.function.BiPredicate<List<Layout.Kind>, List<Cell>> compatible) {
        var remaining = new EnumMap<Layout.Kind, Integer>(Layout.Kind.class);
        for (int i = 0, n = sequence.size(); i < n; i++) { remaining.merge(sequence.get(i), 1, Integer::sum); }
        if (remaining.getOrDefault(Layout.Kind.COMBAT, 0) == 0 || remaining.getOrDefault(Layout.Kind.OUTPOST, 0) != 1) { return null; }
        var main = new ArrayList<Layout.Kind>(); main.add(Layout.Kind.ENTRANCE);
        int combat = remaining.get(Layout.Kind.COMBAT), mainCombat = Math.min(combat, Math.max(2, combat / 2 + 1));
        for (int i = 0; i < mainCombat; i++) { main.add(Layout.Kind.COMBAT); }
        if (remaining.getOrDefault(Layout.Kind.ELITE, 0) > 0) { main.add(Layout.Kind.ELITE); }
        if (remaining.getOrDefault(Layout.Kind.SAFE, 0) > 0) { main.add(1 + (main.size() - 1) / 2, Layout.Kind.SAFE); }
        main.add(Layout.Kind.OUTPOST);
        var path = new ArrayList<Cell>(main.size()); path.add(LayoutGenerator.ENTRANCE_ORIGIN);
        long startMask = 1L << (LayoutGenerator.ENTRANCE_ORIGIN.x() * 6 + LayoutGenerator.ENTRANCE_ORIGIN.z());
        int[] budget = {4000};
        if (!extend(path, startMask, main.size(), random, budget, null, 0, 0, cells -> compatible.test(main, cells))) { return null; }
        var order = new ArrayList<>(main);
        for (int i = 0, n = main.size(); i < n; i++) { remaining.compute(main.get(i), (ignored, value) -> value - 1); }
        for (int i = 0, n = sequence.size(); i < n; i++) {
            var kind = sequence.get(i);
            if (kind == Layout.Kind.BOSS) { continue; }
            if (remaining.getOrDefault(kind, 0) > 0) { order.add(kind); remaining.compute(kind, (ignored, value) -> value - 1); }
        }
        order.add(Layout.Kind.BOSS); return new MainRoutePlan(List.copyOf(order), List.copyOf(path));
    }
    private static boolean extend(ArrayList<Cell> path, long pathMask, int length, Random random, int[] budget, Facing previous, int turns, int straight,
                                  java.util.function.Predicate<List<Cell>> compatible) {
        if (--budget[0] < 0) { return false; }
        int size = path.size();
        var last = path.get(size - 1);
        if (size == length) {
            int required = Math.min(4, length - 1);
            return last.z() <= LayoutGenerator.ENTRANCE_ORIGIN.z() - required
                    && distance(last, LayoutGenerator.ENTRANCE_ORIGIN) >= required && compatible.test(path);
        }
        // Preserve exact RNG draw order of Collections.shuffle(List.of(Facing.values()), random) at every step.
        var directions = new ArrayList<Facing>(4);
        directions.add(FACINGS[0]); directions.add(FACINGS[1]); directions.add(FACINGS[2]); directions.add(FACINGS[3]);
        Collections.shuffle(directions, random);
        int dirCount = 4;
        if (size == 1) { directions.set(0, Facing.NORTH); dirCount = 1; }
        int lastX = last.x(), lastZ = last.z();
        for (int d = 0; d < dirCount; d++) {
            var direction = directions.get(d);
            int nextTurns = turns + (previous != null && previous != direction ? 1 : 0); if (nextTurns > 5) { continue; }
            int nextStraight = previous == direction ? straight + 1 : 1;
            if (nextStraight > 3) { continue; }
            int nx = lastX + direction.dx, nz = lastZ + direction.dz;
            if (nx < 0 || nz < 0 || nx >= 6 || nz >= 6) { continue; }
            long nextBit = 1L << (nx * 6 + nz);
            if ((pathMask & nextBit) != 0L) { continue; }
            boolean adjacentToEarlier = false;
            for (int i = 0, limit = size - 1; i < limit; i++) {
                var c = path.get(i);
                if (Math.abs(c.x() - nx) + Math.abs(c.z() - nz) == 1) { adjacentToEarlier = true; break; }
            }
            if (adjacentToEarlier) { continue; }
            path.add(new Cell(nx, nz));
            if (extend(path, pathMask | nextBit, length, random, budget, direction, nextTurns, nextStraight, compatible)) { return true; }
            path.remove(size);
        }
        return false;
    }
    private static int distance(Cell a, Cell b) { return Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z()); }
}
