package cn.saodg.domain.layout;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record Layout(long seed, String contentHash, List<PlacedRoom> rooms, List<Link> links) {
    public enum Kind { ENTRANCE, COMBAT, ELITE, PUZZLE, SAFE, OUTPOST, BOSS }
    public record PlacedRoom(int index, String definitionId, Kind kind, Cell origin, int rotation,
                             RoomShape shape, List<Port> ports) {
        public PlacedRoom { ports = List.copyOf(ports); }
        public Set<Cell> occupied() {
            Set<Cell> result = new HashSet<>();
            for (Cell cell : shape.cells()) { result.add(cell.add(origin)); }
            return Set.copyOf(result);
        }
    }
    public record Link(int a, String portA, int b, String portB, boolean bossLock) {}
    public Layout { rooms = List.copyOf(rooms); links = List.copyOf(links); }

    public void validate(int gridSize) {
        if (rooms.isEmpty() || rooms.get(0).kind() != Kind.ENTRANCE || links.size() != rooms.size() - 1) {
            throw new IllegalArgumentException("layout needs an entrance");
        }
        Set<Cell> occupied = new HashSet<>();
        Set<String> usedPorts = new HashSet<>();
        Map<Integer, PlacedRoom> byId = new HashMap<>();
        for (PlacedRoom room : rooms) {
            if (byId.put(room.index(), room) != null) { throw new IllegalArgumentException("duplicate room"); }
            for (Cell cell : room.occupied()) {
                if (cell.x() < 0 || cell.z() < 0 || cell.x() >= gridSize || cell.z() >= gridSize
                        || !occupied.add(cell)) { throw new IllegalArgumentException("overlap or out of bounds"); }
            }
        }
        for (Link link : links) {
            if (link.a() == link.b() || !byId.containsKey(link.a()) || !byId.containsKey(link.b())
                    || !usedPorts.add(link.a() + ":" + link.portA())
                    || !usedPorts.add(link.b() + ":" + link.portB())) {
                throw new IllegalArgumentException("invalid or reused connection");
            }
            Port a = port(byId.get(link.a()), link.portA());
            Port b = port(byId.get(link.b()), link.portB());
            if (!matches(byId.get(link.a()).origin(), a, byId.get(link.b()).origin(), b)) {
                throw new IllegalArgumentException("unmatched port volumes");
            }
            if (link.bossLock() && byId.get(link.a()).kind() != Kind.BOSS
                    && byId.get(link.b()).kind() != Kind.BOSS) {
                throw new IllegalArgumentException("unsupported lock outside boss entrance");
            }
        }
        Set<Integer> reached = reachable(false);
        boolean keyReachable = rooms.stream().filter(r -> r.kind() == Kind.OUTPOST)
                .anyMatch(r -> reached.contains(r.index()));
        if (!keyReachable || reachable(true).size() != rooms.size()
                || rooms.stream().filter(r -> r.kind() == Kind.BOSS).anyMatch(r -> reached.contains(r.index()))
                || rooms.stream().filter(r -> r.kind() != Kind.BOSS).anyMatch(r -> !reached.contains(r.index()))
                || rooms.stream().filter(r -> r.kind() == Kind.BOSS).count() != 1) {
            throw new IllegalArgumentException("unreachable objective or key locked behind boss");
        }
    }

    public Set<Integer> reachable(boolean hasBossKey) {
        Set<Integer> reached = new HashSet<>();
        reached.add(0);
        boolean changed;
        do {
            changed = false;
            for (Link link : links) {
                if (link.bossLock() && !hasBossKey) { continue; }
                if (reached.contains(link.a())) { changed |= reached.add(link.b()); }
                if (reached.contains(link.b())) { changed |= reached.add(link.a()); }
            }
        } while (changed);
        return Set.copyOf(reached);
    }

    public static Port port(PlacedRoom room, String id) {
        return room.ports().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    public static boolean matches(Cell originA, Port a, Cell originB, Port b) {
        Point offsetA = new Point(originA.x() * 48, 0, originA.z() * 48);
        Point offsetB = new Point(originB.x() * 48, 0, originB.z() * 48);
        Point shift = new Point(a.facing().dx, 0, a.facing().dz);
        return a.facing().opposite() == b.facing()
                && a.min().add(offsetA).add(shift).equals(b.min().add(offsetB))
                && a.max().add(offsetA).add(shift).equals(b.max().add(offsetB));
    }
}
