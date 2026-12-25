package cn.saodg.domain.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class LayoutGenerator {
    public static final Cell ENTRANCE_ORIGIN = new Cell(2, 5);
    public record Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations, int priority, String portalPort) {
        public Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations, int priority) {
            this(id, kind, shape, ports, rotations, priority, "");
        }
        public Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations) {
            this(id, kind, shape, ports, rotations, 0);
        }
        public Template {
            ports = List.copyOf(ports);
            rotations = List.copyOf(rotations);
            if (portalPort == null || !portalPort.isEmpty() && ports.stream().noneMatch(port -> port.id().equals(portalPort))) { throw new IllegalArgumentException("missing reserved portal endpoint"); }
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
        if (pool.isEmpty()) { throw new IllegalArgumentException("empty pool"); }
        int size = pool.get(0).shape().cellSize();
        if (pool.stream().anyMatch(t -> t.shape().cellSize() != size)) { throw new IllegalArgumentException("mixed cell sizes"); }
        List<Template> canonical = pool.stream().sorted(java.util.Comparator.comparing(Template::id)).toList();
        boolean hasPreferred = canonical.stream().anyMatch(template -> template.priority() > 0);
        var priorities = new java.util.HashMap<String, Integer>();
        var maximumByKind = new java.util.EnumMap<Layout.Kind, Integer>(Layout.Kind.class);
        canonical.forEach(template -> maximumByKind.merge(template.kind(), template.priority(), Math::max));
        int maximumPriority = sequence.stream().mapToInt(kind -> maximumByKind.getOrDefault(kind, 0)).sum();
        var portalPorts = new java.util.HashMap<String, String>();
        canonical.forEach(template -> portalPorts.put(template.id(), template.portalPort()));
        canonical.forEach(template -> priorities.put(template.id(), template.priority()));
        Layout best = null; int bestPriority = -1;
        var exhausted = new java.util.TreeMap<String, Integer>();
        Set<Layout.Kind> largeKinds = new HashSet<>();
        canonical.stream().filter(t -> t.shape().cells().size() > 1 && t.kind() != Layout.Kind.BOSS && t.kind() != Layout.Kind.ENTRANCE)
                .forEach(t -> largeKinds.add(t.kind()));
        int largeTarget = Math.min(Math.min(4, Math.max(2, sequence.size() / 4)), (int) sequence.stream().filter(largeKinds::contains).count());
        // Keep a merged room on the spine and satisfy the remaining large-room
        // quota on branches, without depending on retired multi-exit prototypes.
        int mainLargeTarget = 1;
        var orientations = orientations(canonical);
        var mainOptions = mainOptions(canonical, orientations);
        for (int attempt = 0; attempt < 32; attempt++) {
            Random random = new Random(seed ^ (0x9E3779B97F4A7C15L * attempt));
            var plan = MainRoutePlan.create(sequence, random, (kinds, path) -> compatibleMain(kinds, path, mainOptions)); if (plan == null) { continue; }
            List<Layout.PlacedRoom> rooms = new ArrayList<>();
            List<Layout.Link> links = new ArrayList<>();
            Set<Cell> occupied = new HashSet<>();
            var branchDepth = new java.util.HashMap<Integer, Integer>();
            Set<String> usedPorts = new HashSet<>();
            var tried = new java.util.HashMap<List<Layout.PlacedRoom>, Set<ChoiceGeometry>>();
            boolean failed = false;
            int choices = 0;
            while (true) {
                if (++choices > 2048) { exhausted.merge("search budget", 1, Integer::sum); failed = true; break; }
                if (rooms.size() == plan.order().size()) {
                    if (rooms.stream().filter(room -> room.kind() != Layout.Kind.BOSS && room.shape().cells().size() > 1).count() >= largeTarget) { break; }
                    if (!rewind(rooms, links, occupied, usedPorts, branchDepth)) { failed = true; break; }
                    continue;
                }
                Layout.Kind kind = plan.order().get(rooms.size());
                var prefix = List.copyOf(rooms);
                boolean mainRoom = rooms.size() < plan.cells().size();
                boolean mainLargeUsed = rooms.stream().limit(plan.cells().size()).anyMatch(room -> room.shape().cells().size() > 1);
                long mainLargeCount = rooms.stream().limit(plan.cells().size()).filter(room -> room.shape().cells().size() > 1).count();
                long largeCount = rooms.stream().filter(room -> room.shape().cells().size() > 1).count();
                List<Candidate> candidates = new ArrayList<>();
                List<Template> available = new ArrayList<>(canonical.stream().filter(t -> t.kind() == kind).toList());
                if (rooms.isEmpty() && !available.isEmpty()) { available = new ArrayList<>(List.of(available.get(0))); }
                else { Collections.shuffle(available, random); }
                for (Template template : available) {
                    if (kind == Layout.Kind.BOSS ? !Layout.supportedArenaShape(template.shape())
                            : mainRoom && (rooms.isEmpty() || mainLargeCount >= mainLargeTarget) && template.shape().cells().size() != 1) { continue; }
                    if (mainRoom && template.shape().cells().size() > 4) { continue; }
                    for (int rotation : template.rotations()) {
                        if (rooms.isEmpty() && rotation != template.rotations().stream().min(Integer::compare).orElseThrow()) { continue; }
                        var orientation = orientations.get(template.id()).get(rotation);
                        RoomShape shape = orientation.shape();
                        List<Port> ports = orientation.ports();
                        if (kind == Layout.Kind.BOSS) {
                            var blood = rooms.stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
                            for (var exit : blood.ports()) {
                                if (usedPorts.contains(blood.index() + ":" + exit.id())) { continue; }
                                String reserved = portalPorts.getOrDefault(blood.definitionId(), "");
                                if (!reserved.isEmpty() && !exit.id().equals(reserved)) { continue; }
                                var bossPort = ports.get(0);
                                candidates.add(new Candidate(template, shape, ports, rotation, Layout.BOSS_ARENA_ORIGIN,
                                        new Layout.Link(blood.index(), exit.id(), rooms.size(), bossPort.id(), true, true), orientation));
                            }
                        } else if (rooms.isEmpty()) {
                            candidates.add(new Candidate(template, shape, ports, rotation, ENTRANCE_ORIGIN, null, orientation));
                        } else {
                            for (Layout.PlacedRoom existing : rooms) {
                                if (existing.kind() == Layout.Kind.BOSS || existing.kind() == Layout.Kind.PUZZLE) { continue; }
                                if (mainRoom && existing.index() != rooms.size() - 1) { continue; }
                                if (!mainRoom && kind != Layout.Kind.BOSS && (existing.kind() == Layout.Kind.ENTRANCE || existing.kind() == Layout.Kind.OUTPOST
                                        || branchDepth.getOrDefault(existing.index(), 0) >= 2
                                        || links.stream().filter(link -> link.a() == existing.index() || link.b() == existing.index()).count() >= existing.ports().size())) { continue; }
                                if (kind == Layout.Kind.OUTPOST && existing.kind() != Layout.Kind.COMBAT && existing.kind() != Layout.Kind.ELITE) { continue; }
                                if (kind == Layout.Kind.BOSS && existing.kind() != Layout.Kind.OUTPOST) { continue; }
                                for (Port existingPort : existing.ports()) {
                                    if (mainRoom) {
                                        var previousAnchor = plan.cells().get(rooms.size() - 1); var nextAnchor = plan.cells().get(rooms.size());
                                        if (existingPort.facing().dx != nextAnchor.x() - previousAnchor.x() || existingPort.facing().dz != nextAnchor.z() - previousAnchor.z()) { continue; }
                                    }
                                    if (usedPorts.contains(existing.index() + ":" + existingPort.id())) { continue; }
                                    for (Port port : ports) {
                                        if (port.id().equals(template.portalPort())) { continue; }
                                        if (existingPort.facing().opposite() != port.facing()) { continue; }
                                        int dx = existing.origin().x() * size + existingPort.min().x()
                                                + existingPort.facing().dx - port.min().x();
                                        int dz = existing.origin().z() * size + existingPort.min().z()
                                                + existingPort.facing().dz - port.min().z();
                                        if (Math.floorMod(dx, size) != 0 || Math.floorMod(dz, size) != 0) { continue; }
                                        Cell origin = new Cell(dx / size, dz / size);
                                        if (Layout.matches(existing.origin(), existingPort, origin, port)) {
                                            var link = new Layout.Link(existing.index(), existingPort.id(), rooms.size(),
                                                    port.id(), kind == Layout.Kind.BOSS);
                                            candidates.add(new Candidate(template, shape, ports, rotation, origin, link, orientation));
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
                // Try alternatives before abandoning this route plan. Removing an authored
                // room never authorizes resurrecting a retired four-door prototype as fallback.
                var previousChoices = tried.getOrDefault(prefix, Set.of());
                if (!previousChoices.isEmpty()) { candidates.removeIf(candidate -> previousChoices.contains(geometry(candidate))); }
                if (mainRoom) {
                    candidates.removeIf(c -> !c.shape.cells().stream().anyMatch(cell -> cell.add(c.origin).equals(plan.cells().get(rooms.size()))));
                    candidates.removeIf(c -> plan.cells().stream().skip(rooms.size() + 1).anyMatch(anchor -> c.shape.cells().stream().anyMatch(cell -> cell.add(c.origin).equals(anchor))));
                    if (rooms.size() + 1 < plan.cells().size()) {
                        var currentAnchor = plan.cells().get(rooms.size()); var nextAnchor = plan.cells().get(rooms.size() + 1);
                        var nextKind = plan.order().get(rooms.size() + 1);
                        boolean nextIsSingle = canonical.stream().filter(template -> template.kind() == nextKind).allMatch(template -> template.shape().cells().size() == 1);
                        // A fixed single-cell room cannot absorb a displaced doorway from a
                        // preceding merged room. Keep a real unused exit at its planned cell.
                        candidates.removeIf(c -> c.ports.stream().noneMatch(port ->
                                port.facing().dx == nextAnchor.x() - currentAnchor.x() && port.facing().dz == nextAnchor.z() - currentAnchor.z()
                                        && !port.id().equals(c.template.portalPort()) && (c.link == null || !port.id().equals(c.link.portB()))
                                        && (!(nextIsSingle || mainLargeCount + (c.shape.cells().size() > 1 ? 1 : 0) >= mainLargeTarget)
                                        || c.origin.add(port.min().x() / size + port.facing().dx, port.min().z() / size + port.facing().dz).equals(nextAnchor))));
                    }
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
                    if (rooms.size() == plan.cells().size()) {
                        // Prefer the earliest physically connectable spine room. A curated
                        // two-door room cannot provide a third exit just because its index is 1/2.
                        int earliest = candidates.stream().mapToInt(c -> c.link.a()).min().orElseThrow();
                        candidates.removeIf(c -> c.link.a() != earliest);
                    }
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
                if (candidates.isEmpty()) {
                    exhausted.merge(kind + (mainRoom ? " spine" : " branch"), 1, Integer::sum);
                    if (!rewind(rooms, links, occupied, usedPorts, branchDepth)) { failed = true; break; }
                    continue;
                }
                if (kind == Layout.Kind.OUTPOST && !mainLargeUsed && canonical.stream().anyMatch(template -> Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.SAFE).contains(template.kind())
                        && template.shape().cells().size() > 1 && template.shape().cells().size() <= 4)) {
                    if (!rewind(rooms, links, occupied, usedPorts, branchDepth)) { failed = true; break; }
                    continue;
                }
                Candidate c = candidates.get(random.nextInt(candidates.size()));
                tried.computeIfAbsent(prefix, ignored -> new HashSet<>()).add(geometry(c));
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
            if (!failed && rooms.stream().filter(room -> room.kind() != Layout.Kind.BOSS && room.shape().cells().size() > 1).count() >= largeTarget) {
                Layout layout = new Layout(seed, hash, rooms, links);
                layout.validate(6);
                if (!hasPreferred) { return layout; }
                int score = rooms.stream().mapToInt(room -> priorities.getOrDefault(room.definitionId(), 0)).sum();
                if (score == maximumPriority) { return layout; }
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
        throw new IllegalStateException("layout exhausted bounded attempts; seed=" + seed + ", content=" + hash + ", failures=" + exhausted);
    }

    private boolean fits(Candidate c, Set<Cell> occupied) {
        if (c.template.kind() == Layout.Kind.BOSS) {
            return c.origin.equals(Layout.BOSS_ARENA_ORIGIN) && Layout.supportedArenaShape(c.shape)
                    && c.shape.cells().stream().map(cell -> cell.add(c.origin)).allMatch(cell -> Layout.reservedArenaCell(cell) && !occupied.contains(cell));
        }
        for (Cell cell : c.shape.cells()) {
            Cell at = cell.add(c.origin);
            if (at.x() < 0 || at.z() < 0 || at.x() >= 6 || at.z() >= 6 || occupied.contains(at)) { return false; }
        }
        return true;
    }

    private static boolean rewind(List<Layout.PlacedRoom> rooms, List<Layout.Link> links, Set<Cell> occupied,
                                  Set<String> usedPorts, java.util.Map<Integer, Integer> branchDepth) {
        if (rooms.size() <= 1) { return false; }
        int removed = rooms.remove(rooms.size() - 1).index();
        links.removeIf(link -> link.a() == removed || link.b() == removed);
        branchDepth.remove(removed); occupied.clear(); usedPorts.clear();
        rooms.forEach(room -> occupied.addAll(room.occupied()));
        links.forEach(link -> { usedPorts.add(link.a() + ":" + link.portA()); usedPorts.add(link.b() + ":" + link.portB()); });
        return true;
    }

    private record Candidate(Template template, RoomShape shape, List<Port> ports, int rotation,
                             Cell origin, Layout.Link link, Orientation orientation) {}
    private record PortGeometry(Point min, Point max, Facing facing, boolean portal) {}
    private record MainOption(Layout.Kind kind, RoomShape shape, List<PortGeometry> ports) {}
    private record Orientation(RoomShape shape, List<Port> ports, List<PortGeometry> geometry,
                               java.util.Map<String, PortGeometry> entries) {}
    /** Immutable geometry is compiled once per template rotation, never per search candidate. */
    private static java.util.Map<String, java.util.Map<Integer, Orientation>> orientations(List<Template> templates) {
        var result = new java.util.HashMap<String, java.util.Map<Integer, Orientation>>();
        for (var template : templates) {
            var rotations = new java.util.HashMap<Integer, Orientation>();
            for (int rotation : template.rotations()) {
                var ports = template.ports().stream().map(port -> port.rotate(template.shape(), rotation, template.shape().cellSize())).toList();
                var entries = new java.util.HashMap<String, PortGeometry>();
                ports.forEach(port -> entries.put(port.id(), new PortGeometry(port.min(), port.max(), port.facing(), port.id().equals(template.portalPort()))));
                var geometry = entries.values().stream().sorted(java.util.Comparator.comparing(PortGeometry::toString)).toList();
                rotations.put(rotation, new Orientation(template.shape().rotate(rotation), ports, geometry, java.util.Map.copyOf(entries)));
            }
            result.put(template.id(), rotations);
        }
        return result;
    }
    private static java.util.Map<Layout.Kind, Set<MainOption>> mainOptions(List<Template> templates,
            java.util.Map<String, java.util.Map<Integer, Orientation>> orientations) {
        var result = new java.util.EnumMap<Layout.Kind, Set<MainOption>>(Layout.Kind.class);
        String entrance = templates.stream().filter(template -> template.kind() == Layout.Kind.ENTRANCE).map(Template::id).findFirst().orElse("");
        for (var template : templates) {
            if (template.shape().cells().size() > 4 || template.kind() == Layout.Kind.ENTRANCE && !template.id().equals(entrance)) { continue; }
            for (int rotation : template.rotations()) {
                if (template.kind() == Layout.Kind.ENTRANCE && (template.shape().cells().size() != 1 || rotation != template.rotations().stream().min(Integer::compare).orElseThrow())) { continue; }
                var orientation = orientations.get(template.id()).get(rotation);
                var ports = orientation.geometry().stream().filter(port -> !port.portal()).toList();
                result.computeIfAbsent(template.kind(), ignored -> new HashSet<>()).add(new MainOption(template.kind(), orientation.shape(), ports));
            }
        }
        return result;
    }
    private static boolean compatibleMain(List<Layout.Kind> kinds, List<Cell> path, java.util.Map<Layout.Kind, Set<MainOption>> options) {
        boolean merged = false;
        for (int index = 0; index < kinds.size(); index++) {
            Cell anchor = path.get(index), before = index == 0 ? null : path.get(index - 1), after = index + 1 == path.size() ? null : path.get(index + 1);
            boolean found = false;
            for (var option : options.getOrDefault(kinds.get(index), Set.of())) {
                int size = option.shape().cellSize();
                for (Cell local : option.shape().cells()) {
                    Cell origin = new Cell(anchor.x() - local.x(), anchor.z() - local.z());
                    var cells = option.shape().cells().stream().map(cell -> cell.add(origin)).toList();
                    if (cells.stream().anyMatch(cell -> cell.x() < 0 || cell.z() < 0 || cell.x() >= 6 || cell.z() >= 6
                            || !cell.equals(anchor) && path.contains(cell))) { continue; }
                    boolean entry = before == null, exit = after == null;
                    for (var port : option.ports()) {
                        if (!origin.add(port.min().x() / size, port.min().z() / size).equals(anchor)) { continue; }
                        if (before != null && anchor.add(port.facing().dx, port.facing().dz).equals(before)) { entry = true; }
                        if (after != null && anchor.add(port.facing().dx, port.facing().dz).equals(after)) { exit = true; }
                    }
                    if (entry && exit) { found = true; merged |= option.shape().cells().size() > 1; break; }
                }
            }
            if (!found) { return false; }
        }
        boolean needsMerged = kinds.stream().flatMap(kind -> options.getOrDefault(kind, Set.of()).stream()).anyMatch(option -> option.shape().cells().size() > 1);
        return !needsMerged || merged;
    }
    private record ChoiceGeometry(Layout.Kind kind, RoomShape shape, List<PortGeometry> ports, Cell origin,
                                  int parent, String parentPort, PortGeometry entry) {}
    private static ChoiceGeometry geometry(Candidate candidate) {
        var ports = candidate.orientation.geometry();
        PortGeometry entry = candidate.link == null ? null : candidate.orientation.entries().get(candidate.link.portB());
        return new ChoiceGeometry(candidate.template.kind(), candidate.shape, ports, candidate.origin,
                candidate.link == null ? -1 : candidate.link.a(), candidate.link == null ? "" : candidate.link.portA(), entry);
    }
}
