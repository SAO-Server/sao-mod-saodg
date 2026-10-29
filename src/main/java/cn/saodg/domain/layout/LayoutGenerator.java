package cn.saodg.domain.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class LayoutGenerator {
    public static final Cell ENTRANCE_ORIGIN = new Cell(2, 5);
    public record Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations, int priority) {
        public Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations) {
            this(id, kind, shape, ports, rotations, 0);
        }
        public Template {
            ports = List.copyOf(ports);
            rotations = List.copyOf(rotations);
            if (ports.isEmpty() || rotations.isEmpty()) { throw new IllegalArgumentException("no ports/rotations"); }
            if (priority < 0 || priority > 100) { throw new IllegalArgumentException("invalid room selection priority"); }
        }
    }

    public Layout generate(long seed, String hash, List<Layout.Kind> sequence, List<Template> pool) {
        return generate(seed, hash, sequence, pool, true);
    }
    private Layout generate(long seed, String hash, List<Layout.Kind> sequence, List<Template> pool, boolean prefer) {
        if (sequence.isEmpty() || sequence.get(0) != Layout.Kind.ENTRANCE
                || sequence.get(sequence.size() - 1) != Layout.Kind.BOSS) {
            throw new IllegalArgumentException("entrance and boss endpoints required");
        }
        // Input order is canonicalized so resource discovery order never affects a seed.
        List<Template> canonical = pool.stream().sorted(java.util.Comparator.comparing(Template::id)).toList();
        boolean hasPreferred = canonical.stream().anyMatch(template -> template.priority() > 0);
        var priorities = new java.util.HashMap<String, Integer>();
        canonical.forEach(template -> priorities.put(template.id(), template.priority()));
        Layout best = null; int bestPriority = -1;
        Set<Layout.Kind> largeKinds = new HashSet<>();
        canonical.stream().filter(t -> t.shape().cells().size() > 1 && t.kind() != Layout.Kind.BOSS && t.kind() != Layout.Kind.ENTRANCE)
                .forEach(t -> largeKinds.add(t.kind()));
        int largeTarget = Math.min(Math.min(4, Math.max(2, sequence.size() / 4)), (int) sequence.stream().filter(largeKinds::contains).count());
        int mainLargeTarget = Math.max(1, (largeTarget + 1) / 2);
        for (int attempt = 0; attempt < 32; attempt++) {
            Random random = new Random(seed ^ (0x9E3779B97F4A7C15L * attempt));
            var plan = MainRoutePlan.create(sequence, random); if (plan == null) { continue; }
            List<Layout.PlacedRoom> rooms = new ArrayList<>();
            List<Layout.Link> links = new ArrayList<>();
            Set<Cell> occupied = new HashSet<>();
            var branchDepth = new java.util.HashMap<Integer, Integer>();
            Set<String> usedPorts = new HashSet<>();
            boolean failed = false;
            for (Layout.Kind kind : plan.order()) {
                boolean mainRoom = rooms.size() < plan.cells().size();
                boolean mainLargeUsed = rooms.stream().limit(plan.cells().size()).anyMatch(room -> room.shape().cells().size() > 1);
                long mainLargeCount = rooms.stream().limit(plan.cells().size()).filter(room -> room.shape().cells().size() > 1).count();
                long largeCount = rooms.stream().filter(room -> room.shape().cells().size() > 1).count();
                List<Candidate> candidates = new ArrayList<>();
                List<Template> available = new ArrayList<>(canonical.stream().filter(t -> t.kind() == kind).toList());
                if (rooms.isEmpty() && !available.isEmpty()) { available = new ArrayList<>(List.of(available.get(0))); }
                else { Collections.shuffle(available, random); }
                for (Template template : available) {
                    if ((kind == Layout.Kind.BOSS || mainRoom && (rooms.isEmpty() || mainLargeCount >= mainLargeTarget)) && template.shape().cells().size() != 1) { continue; }
                    if (mainRoom && template.shape().cells().size() > 4) { continue; }
                    for (int rotation : template.rotations()) {
                        if (rooms.isEmpty() && rotation != template.rotations().stream().min(Integer::compare).orElseThrow()) { continue; }
                        RoomShape shape = template.shape().rotate(rotation);
                        List<Port> ports = template.ports().stream()
                                .map(p -> p.rotate(template.shape(), rotation, 48)).toList();
                        if (kind == Layout.Kind.BOSS) {
                            var blood = rooms.stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
                            for (var exit : blood.ports()) {
                                if (usedPorts.contains(blood.index() + ":" + exit.id())) { continue; }
                                var bossPort = ports.get(0);
                                candidates.add(new Candidate(template, shape, ports, rotation, Layout.BOSS_ARENA_ORIGIN,
                                        new Layout.Link(blood.index(), exit.id(), rooms.size(), bossPort.id(), true, true)));
                            }
                        } else if (rooms.isEmpty()) {
                            candidates.add(new Candidate(template, shape, ports, rotation, ENTRANCE_ORIGIN, null));
                        } else {
                            for (Layout.PlacedRoom existing : rooms) {
                                if (existing.kind() == Layout.Kind.BOSS || existing.kind() == Layout.Kind.PUZZLE) { continue; }
                                if (mainRoom && existing.index() != rooms.size() - 1) { continue; }
                                if (!mainRoom && kind != Layout.Kind.BOSS && (existing.kind() == Layout.Kind.ENTRANCE || existing.kind() == Layout.Kind.OUTPOST
                                        || branchDepth.getOrDefault(existing.index(), 0) >= 2
                                        || links.stream().filter(link -> link.a() == existing.index() || link.b() == existing.index()).count() >= 3)) { continue; }
                                if (kind == Layout.Kind.OUTPOST && existing.kind() != Layout.Kind.COMBAT && existing.kind() != Layout.Kind.ELITE) { continue; }
                                if (kind == Layout.Kind.BOSS && existing.kind() != Layout.Kind.OUTPOST) { continue; }
                                for (Port existingPort : existing.ports()) {
                                    if (mainRoom) {
                                        var previousAnchor = plan.cells().get(rooms.size() - 1); var nextAnchor = plan.cells().get(rooms.size());
                                        if (existingPort.facing().dx != nextAnchor.x() - previousAnchor.x() || existingPort.facing().dz != nextAnchor.z() - previousAnchor.z()) { continue; }
                                    }
                                    if (usedPorts.contains(existing.index() + ":" + existingPort.id())) { continue; }
                                    for (Port port : ports) {
                                        if (existingPort.facing().opposite() != port.facing()) { continue; }
                                        int dx = existing.origin().x() * 48 + existingPort.min().x()
                                                + existingPort.facing().dx - port.min().x();
                                        int dz = existing.origin().z() * 48 + existingPort.min().z()
                                                + existingPort.facing().dz - port.min().z();
                                        if (Math.floorMod(dx, 48) != 0 || Math.floorMod(dz, 48) != 0) { continue; }
                                        Cell origin = new Cell(dx / 48, dz / 48);
                                        if (Layout.matches(existing.origin(), existingPort, origin, port)) {
                                            var link = new Layout.Link(existing.index(), existingPort.id(), rooms.size(),
                                                    port.id(), kind == Layout.Kind.BOSS);
                                            candidates.add(new Candidate(template, shape, ports, rotation, origin, link));
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // Prefer unused templates, while allowing explicit small prototype pools.
                Set<String> selected = new HashSet<>();
                rooms.forEach(r -> selected.add(r.definitionId()));
                candidates.removeIf(c -> !fits(c, occupied));
                if (mainRoom) {
                    candidates.removeIf(c -> !c.shape.cells().stream().anyMatch(cell -> cell.add(c.origin).equals(plan.cells().get(rooms.size()))));
                    candidates.removeIf(c -> plan.cells().stream().skip(rooms.size() + 1).anyMatch(anchor -> c.shape.cells().stream().anyMatch(cell -> cell.add(c.origin).equals(anchor))));
                    if (mainLargeCount < mainLargeTarget && !rooms.isEmpty() && candidates.stream().anyMatch(c -> c.shape.cells().size() > 1)) {
                        candidates.removeIf(c -> c.shape.cells().size() == 1);
                    }
                    // The first branch must attach near the entrance. Two-port refined halls can
                    // consume both main-route ports, so reserve an actual spare junction first.
                    if (hasPreferred && rooms.size() == 2 && plan.order().size() > plan.cells().size() + 1
                            && rooms.get(1).ports().size() < 3 && candidates.stream().anyMatch(c -> c.ports.size() >= 3)) {
                        candidates.removeIf(c -> c.ports.size() < 3);
                    }
                }
                else if (kind == Layout.Kind.BOSS) { candidates.removeIf(c -> !c.origin.equals(Layout.BOSS_ARENA_ORIGIN)); }
                else if (!candidates.isEmpty()) {
                    if (rooms.size() == plan.cells().size()) { candidates.removeIf(c -> c.link.a() != 1 && c.link.a() != 2); }
                    if (candidates.isEmpty()) { failed = true; break; }
                    if (largeCount < largeTarget && candidates.stream().anyMatch(c -> c.shape.cells().size() > 1)) {
                        candidates.removeIf(c -> c.shape.cells().size() == 1);
                    }
                    int depth = candidates.stream().mapToInt(c -> branchDepth.getOrDefault(c.link.a(), 0)).min().orElseThrow();
                    candidates.removeIf(c -> branchDepth.getOrDefault(c.link.a(), 0) != depth);
                    long load = candidates.stream().mapToLong(c -> links.stream().filter(link -> link.a() == c.link.a() || link.b() == c.link.a()).count()).min().orElseThrow();
                    candidates.removeIf(c -> links.stream().filter(link -> link.a() == c.link.a() || link.b() == c.link.a()).count() != load);
                }
                if (prefer) {
                    int priority = candidates.stream().mapToInt(c -> c.template.priority()).max().orElse(0);
                    candidates.removeIf(c -> c.template.priority() < priority);
                }
                boolean hasUnused = candidates.stream().anyMatch(c -> !selected.contains(c.template.id()));
                if (hasUnused) { candidates.removeIf(c -> selected.contains(c.template.id())); }
                if (candidates.isEmpty()) { failed = true; break; }
                if (kind == Layout.Kind.OUTPOST && !mainLargeUsed && canonical.stream().anyMatch(template -> Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.SAFE).contains(template.kind())
                        && template.shape().cells().size() > 1 && template.shape().cells().size() <= 4)) { failed = true; break; }
                Candidate c = candidates.get(random.nextInt(candidates.size()));
                var room = new Layout.PlacedRoom(rooms.size(), c.template.id(), kind, c.origin,
                        c.rotation, c.shape, c.ports);
                rooms.add(room);
                branchDepth.put(room.index(), mainRoom || kind == Layout.Kind.BOSS ? 0 : branchDepth.getOrDefault(c.link.a(), 0) + 1);
                occupied.addAll(room.occupied());
                if (c.link != null) {
                    links.add(c.link);
                    usedPorts.add(c.link.a() + ":" + c.link.portA());
                    usedPorts.add(c.link.b() + ":" + c.link.portB());
                }
            }
            if (!failed && rooms.stream().filter(room -> room.shape().cells().size() > 1).count() >= largeTarget) {
                Layout layout = new Layout(seed, hash, rooms, links);
                layout.validate(6);
                if (!hasPreferred) { return layout; }
                int score = rooms.stream().mapToInt(room -> priorities.getOrDefault(room.definitionId(), 0)).sum();
                if (score > bestPriority) { best = layout; bestPriority = score; }
            }
        }
        if (best != null) { return best; }
        if (pool.stream().anyMatch(template -> template.priority() > 0)) {
            if (prefer) { return generate(seed, hash, sequence, pool, false); }
            var fallback = pool.stream().filter(template -> template.priority() == 0).toList();
            if (sequence.stream().allMatch(kind -> fallback.stream().anyMatch(template -> template.kind() == kind))) {
                return generate(seed, hash, sequence, fallback, false);
            }
        }
        throw new IllegalStateException("layout exhausted bounded attempts; seed=" + seed + ", content=" + hash);
    }

    private boolean fits(Candidate c, Set<Cell> occupied) {
        if (c.template.kind() == Layout.Kind.BOSS) { return c.origin.equals(Layout.BOSS_ARENA_ORIGIN) && c.shape.cells().size() == 1 && !occupied.contains(c.origin); }
        for (Cell cell : c.shape.cells()) {
            Cell at = cell.add(c.origin);
            if (at.x() < 0 || at.z() < 0 || at.x() >= 6 || at.z() >= 6 || occupied.contains(at)) { return false; }
        }
        return true;
    }

    private record Candidate(Template template, RoomShape shape, List<Port> ports, int rotation,
                             Cell origin, Layout.Link link) {}
}
