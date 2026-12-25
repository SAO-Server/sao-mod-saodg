package cn.saodg.domain.layout;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record Layout(long seed, String contentHash, List<PlacedRoom> rooms, List<Link> links) {
    public static final Cell BOSS_ARENA_ORIGIN = new Cell(8, 2);
    public static boolean supportedArenaShape(RoomShape shape) {
        return shape.width() == 1 && shape.depth() == 1 && shape.cells().size() == 1
                || shape.width() == 2 && shape.depth() == 2 && shape.cells().size() == 4;
    }
    public static boolean reservedArenaCell(Cell cell) {
        return cell.x() >= BOSS_ARENA_ORIGIN.x() && cell.x() < BOSS_ARENA_ORIGIN.x() + 2
                && cell.z() >= BOSS_ARENA_ORIGIN.z() && cell.z() < BOSS_ARENA_ORIGIN.z() + 2;
    }
    public enum Kind { ENTRANCE, COMBAT, ELITE, PUZZLE, SAFE, OUTPOST, BOSS }
    public record PlacedRoom(int index, String definitionId, Kind kind, Cell origin, int rotation,
                             RoomShape shape, List<Port> ports) {
        public PlacedRoom {
            ports = List.copyOf(ports);
            if (ports.stream().anyMatch(port -> port.cellSize() != shape.cellSize())) {
                throw new IllegalArgumentException("port and room cell sizes differ");
            }
        }
        public Set<Cell> occupied() {
            Set<Cell> result = new HashSet<>();
            for (Cell cell : shape.cells()) { result.add(cell.add(origin)); }
            return Set.copyOf(result);
        }
    }
    public record Link(int a, String portA, int b, String portB, boolean bossLock, boolean portal) {
        public Link(int a, String portA, int b, String portB, boolean bossLock) { this(a, portA, b, portB, bossLock, false); }
    }
    public Layout {
        rooms = List.copyOf(rooms);
        links = List.copyOf(links);
        if (rooms.stream().map(r -> r.shape().cellSize()).distinct().count() > 1) {
            throw new IllegalArgumentException("mixed cell sizes");
        }
    }
    public int stride() { return rooms.get(0).shape().stride(); }

    public void validate(int gridSize) {
        if (rooms.isEmpty() || rooms.get(0).kind() != Kind.ENTRANCE || links.size() != rooms.size() - 1) {
            throw new IllegalArgumentException("layout needs an entrance");
        }
        Set<Cell> occupied = new HashSet<>();
        Set<String> usedPorts = new HashSet<>();
        Map<Integer, PlacedRoom> byId = new HashMap<>();
        for (PlacedRoom room : rooms) {
            if (byId.put(room.index(), room) != null) { throw new IllegalArgumentException("duplicate room"); }
            boolean detached = room.kind() == Kind.BOSS && room.origin().equals(BOSS_ARENA_ORIGIN);
            if (detached && !supportedArenaShape(room.shape())) { throw new IllegalArgumentException("boss arena must fit its reserved single or 2x2 footprint"); }
            for (Cell cell : room.occupied()) {
                if ((!detached && (cell.x() < 0 || cell.z() < 0 || cell.x() >= gridSize || cell.z() >= gridSize))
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
            if (link.portal()) {
                var first = byId.get(link.a()); var second = byId.get(link.b());
                var boss = first.kind() == Kind.BOSS ? first : second;
                var blood = first.kind() == Kind.OUTPOST ? first : second;
                if (!link.bossLock() || boss.kind() != Kind.BOSS || blood.kind() != Kind.OUTPOST || !boss.origin().equals(BOSS_ARENA_ORIGIN)) {
                    throw new IllegalArgumentException("portal must connect blood to its detached boss arena");
                }
            } else if (!matches(byId.get(link.a()).origin(), a, byId.get(link.b()).origin(), b)) {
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
        for (var room : rooms) {
            if (room.kind() == Kind.BOSS && room.origin().equals(BOSS_ARENA_ORIGIN)
                    && links.stream().filter(link -> link.a() == room.index() || link.b() == room.index()).anyMatch(link -> !link.portal())) {
                throw new IllegalArgumentException("detached arena cannot have a walking connection");
            }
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
        if (a.cellSize() != b.cellSize()) { return false; }
        Point offsetA = new Point(originA.x() * a.cellSize(), 0, originA.z() * a.cellSize());
        Point offsetB = new Point(originB.x() * a.cellSize(), 0, originB.z() * a.cellSize());
        Point shift = new Point(a.facing().dx, 0, a.facing().dz);
        return a.facing().opposite() == b.facing()
                && a.min().add(offsetA).add(shift).equals(b.min().add(offsetB))
                && a.max().add(offsetA).add(shift).equals(b.max().add(offsetB));
    }
}
