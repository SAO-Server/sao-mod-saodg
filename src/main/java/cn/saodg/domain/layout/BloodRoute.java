package cn.saodg.domain.layout;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The entrance-to-blood route owns wither doors; side branches never inherit combat locks. */
public record BloodRoute(List<Integer> rooms, Map<Integer, Integer> keySources) {
    public BloodRoute { rooms = List.copyOf(rooms); keySources = Map.copyOf(keySources); }
    public static BloodRoute of(Layout layout) {
        int target = layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow().index();
        Map<Integer, Integer> parent = new HashMap<>(), parentLink = new HashMap<>();
        var queue = new ArrayDeque<Integer>(); parent.put(0, -1); queue.add(0);
        while (!queue.isEmpty()) {
            int current = queue.remove();
            for (int index = 0; index < layout.links().size(); index++) {
                var link = layout.links().get(index); if (link.bossLock()) { continue; }
                int next = link.a() == current ? link.b() : link.b() == current ? link.a() : -1;
                if (next >= 0 && !parent.containsKey(next)) { parent.put(next, current); parentLink.put(next, index); queue.add(next); }
            }
        }
        if (!parent.containsKey(target)) { throw new IllegalArgumentException("blood room is unreachable"); }
        var path = new ArrayList<Integer>();
        for (int room = target; room >= 0; room = parent.get(room)) { path.add(room); }
        Collections.reverse(path); Map<Integer, Integer> gates = new HashMap<>();
        for (int i = 1; i < path.size() - 1; i++) {
            if (layout.rooms().get(path.get(i)).kind() == Layout.Kind.SAFE) { continue; }
            int exit = i + 1;
            while (exit < path.size() - 1 && layout.rooms().get(path.get(exit)).kind() == Layout.Kind.SAFE) { exit++; }
            gates.put(parentLink.get(path.get(exit)), path.get(i));
        }
        return new BloodRoute(path, gates);
    }
    public boolean locked(int door, Set<Integer> opened) { return keySources.containsKey(door) && !opened.contains(door); }
    public boolean canOpen(int door, Set<Integer> completed, Set<Integer> opened) {
        return locked(door, opened) && completed.contains(keySources.get(door));
    }
    public int keys(Set<Integer> completed, Set<Integer> opened) {
        return (int) keySources.entrySet().stream().filter(entry -> completed.contains(entry.getValue()) && !opened.contains(entry.getKey())).count();
    }
    public boolean ready(Set<Integer> completed) {
        return keySources.values().stream().allMatch(completed::contains);
    }
}
