package cn.saodg.domain.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class LayoutGenerator {
    public static final Cell ENTRANCE_ORIGIN = new Cell(2, 5);
    public record Template(String id, Layout.Kind kind, RoomShape shape, List<Port> ports, List<Integer> rotations) {
        public Template {
            ports = List.copyOf(ports);
            rotations = List.copyOf(rotations);
            if (ports.isEmpty() || rotations.isEmpty()) { throw new IllegalArgumentException("no ports/rotations"); }
        }
    }

    public Layout generate(long seed, String hash, List<Layout.Kind> sequence, List<Template> pool) {
        if (sequence.isEmpty() || sequence.get(0) != Layout.Kind.ENTRANCE
                || sequence.get(sequence.size() - 1) != Layout.Kind.BOSS) {
            throw new IllegalArgumentException("entrance and boss endpoints required");
        }
        // Input order is canonicalized so resource discovery order never affects a seed.
        List<Template> canonical = pool.stream().sorted(java.util.Comparator.comparing(Template::id)).toList();
        for (int attempt = 0; attempt < 32; attempt++) {
            Random random = new Random(seed ^ (0x9E3779B97F4A7C15L * attempt));
            List<Layout.PlacedRoom> rooms = new ArrayList<>();
            List<Layout.Link> links = new ArrayList<>();
            Set<Cell> occupied = new HashSet<>();
            Set<String> usedPorts = new HashSet<>();
            boolean failed = false;
            for (Layout.Kind kind : sequence) {
                List<Candidate> candidates = new ArrayList<>();
                List<Template> available = new ArrayList<>(canonical.stream().filter(t -> t.kind() == kind).toList());
                if (rooms.isEmpty() && !available.isEmpty()) { available = new ArrayList<>(List.of(available.get(0))); }
                else { Collections.shuffle(available, random); }
                for (Template template : available) {
                    for (int rotation : template.rotations()) {
                        if (rooms.isEmpty() && rotation != template.rotations().stream().min(Integer::compare).orElseThrow()) { continue; }
                        RoomShape shape = template.shape().rotate(rotation);
                        List<Port> ports = template.ports().stream()
                                .map(p -> p.rotate(template.shape(), rotation, 48)).toList();
                        if (rooms.isEmpty()) {
                            candidates.add(new Candidate(template, shape, ports, rotation, ENTRANCE_ORIGIN, null));
                        } else {
                            for (Layout.PlacedRoom existing : rooms) {
                                if (existing.kind() == Layout.Kind.BOSS) { continue; }
                                if (kind == Layout.Kind.OUTPOST && existing.kind() != Layout.Kind.COMBAT && existing.kind() != Layout.Kind.ELITE) { continue; }
                                if (kind == Layout.Kind.BOSS && existing.kind() != Layout.Kind.OUTPOST) { continue; }
                                for (Port existingPort : existing.ports()) {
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
                boolean hasUnused = candidates.stream().anyMatch(c -> !selected.contains(c.template.id()));
                if (hasUnused) { candidates.removeIf(c -> selected.contains(c.template.id())); }
                if (candidates.isEmpty()) { failed = true; break; }
                Candidate c = candidates.get(random.nextInt(candidates.size()));
                var room = new Layout.PlacedRoom(rooms.size(), c.template.id(), kind, c.origin,
                        c.rotation, c.shape, c.ports);
                rooms.add(room);
                occupied.addAll(room.occupied());
                if (c.link != null) {
                    links.add(c.link);
                    usedPorts.add(c.link.a() + ":" + c.link.portA());
                    usedPorts.add(c.link.b() + ":" + c.link.portB());
                }
            }
            if (!failed) {
                Layout layout = new Layout(seed, hash, rooms, links);
                layout.validate(6);
                return layout;
            }
        }
        throw new IllegalStateException("layout exhausted 32 attempts; seed=" + seed + ", content=" + hash);
    }

    private boolean fits(Candidate c, Set<Cell> occupied) {
        for (Cell cell : c.shape.cells()) {
            Cell at = cell.add(c.origin);
            if (at.x() < 0 || at.z() < 0 || at.x() >= 6 || at.z() >= 6 || occupied.contains(at)) { return false; }
        }
        return true;
    }

    private record Candidate(Template template, RoomShape shape, List<Port> ports, int rotation,
                             Cell origin, Layout.Link link) {}
}
