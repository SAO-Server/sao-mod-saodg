package cn.saodg.domain.puzzle;

import java.util.ArrayList;
import java.util.List;

/** In-game six-terminal bridge topology. Windings and supply starts stay fixed. */
public final class DeltaStarWiring {
    public enum Terminal { U1, V1, W1, U2, V2, W2, STAR }
    public record Bridge(Terminal from, Terminal to) {
        public Bridge { if (from == null || to == null || from == to) { throw new IllegalArgumentException("invalid bridge"); } }
    }
    private static final Terminal[] ENDS = {Terminal.U2, Terminal.V2, Terminal.W2};
    private static final Terminal[] DELTA = {Terminal.V1, Terminal.W1, Terminal.U1};
    private static final Terminal[] STARTS = {Terminal.U1, Terminal.V1, Terminal.W1};

    /** 0=original delta bridge, 1=disconnected, 2=star bus, 3=bypass own winding. */
    public static Terminal target(int control, int route) {
        if (control < 0 || control > 2 || route < 0 || route > 3) { throw new IllegalArgumentException("invalid wiring route"); }
        return switch (route) {
            case 0 -> DELTA[control]; case 1 -> null; case 2 -> Terminal.STAR;
            default -> STARTS[control];
        };
    }
    public static List<Bridge> bridges(List<Integer> controls) {
        if (controls.size() != 3) { throw new IllegalArgumentException("three winding ends required"); }
        var edges = new ArrayList<Bridge>();
        for (int i = 0; i < 3; i++) { var to = target(i, controls.get(i)); if (to != null) { edges.add(new Bridge(ENDS[i], to)); } }
        return List.copyOf(edges);
    }
    /** Contactors switch all three winding ends together; supply is shown separately. */
    public static List<Bridge> contactorBridges(List<Integer> contacts) {
        if (contacts.size() != 3 || contacts.stream().anyMatch(v -> v < 0 || v > 1)
                || contacts.get(1) == 1 && contacts.get(2) == 1) { throw new IllegalArgumentException("invalid contactors"); }
        return contacts.get(1) == 1 ? bridges(List.of(2, 2, 2))
                : contacts.get(2) == 1 ? bridges(List.of(0, 0, 0)) : List.of();
    }
    public static boolean isStar(List<Bridge> bridges) {
        int[] parent = components(bridges); int common = find(parent, Terminal.U2.ordinal());
        if (find(parent, Terminal.V2.ordinal()) != common || find(parent, Terminal.W2.ordinal()) != common) { return false; }
        for (var start : STARTS) { if (find(parent, start.ordinal()) == common) { return false; } }
        return find(parent, 0) != find(parent, 1) && find(parent, 0) != find(parent, 2) && find(parent, 1) != find(parent, 2);
    }
    public static boolean shortCircuit(List<Bridge> bridges) {
        int[] parent = components(bridges);
        for (int i = 0; i < 3; i++) {
            if (find(parent, STARTS[i].ordinal()) == find(parent, ENDS[i].ordinal())) { return true; }
            for (int j = i + 1; j < 3; j++) {
                if (find(parent, STARTS[i].ordinal()) == find(parent, STARTS[j].ordinal())) { return true; }
            }
        }
        return false;
    }
    public static boolean isDelta(List<Bridge> bridges) {
        int[] parent = components(bridges);
        if (shortCircuit(bridges)) { return false; }
        for (int i = 0; i < 3; i++) {
            if (find(parent, ENDS[i].ordinal()) != find(parent, DELTA[i].ordinal())
                    || find(parent, ENDS[i].ordinal()) == find(parent, Terminal.STAR.ordinal())) { return false; }
        }
        return true;
    }
    public static List<Integer> starConnections(List<Integer> controls) {
        int[] parent = components(bridges(controls)); int common = find(parent, Terminal.STAR.ordinal());
        boolean isolated = true; for (var start : STARTS) { isolated &= find(parent, start.ordinal()) != common; }
        var values = new ArrayList<Integer>(); for (var end : ENDS) { values.add(isolated && find(parent, end.ordinal()) == common ? 1 : 0); }
        return List.copyOf(values);
    }
    private static int[] components(List<Bridge> bridges) {
        int[] parent = {0, 1, 2, 3, 4, 5, 6};
        for (var edge : bridges) { parent[find(parent, edge.from().ordinal())] = find(parent, edge.to().ordinal()); }
        return parent;
    }
    private static int find(int[] parent, int node) { while (parent[node] != node) { node = parent[node]; } return node; }
    private DeltaStarWiring() {}
}
