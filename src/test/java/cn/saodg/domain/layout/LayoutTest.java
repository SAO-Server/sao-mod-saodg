package cn.saodg.domain.layout;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class LayoutTest {
    private static final RoomShape SINGLE = new RoomShape(1, 1, Set.of(new Cell(0, 0)));
    private static final List<Port> PORTS = List.of(
            new Port("n", new Point(21, 2, 0), new Point(26, 6, 0), Facing.NORTH),
            new Port("e", new Point(47, 2, 21), new Point(47, 6, 26), Facing.EAST),
            new Port("s", new Point(21, 2, 47), new Point(26, 6, 47), Facing.SOUTH),
            new Port("w", new Point(0, 2, 21), new Point(0, 6, 26), Facing.WEST));

    @ParameterizedTest
    @ValueSource(strings = {"trial", "standard", "elite"})
    void tenThousandActualContentSeedsAreReachableAndKeysPrecedeLocks(String difficulty) throws Exception {
        var json = JsonParser.parseString(Files.readString(Path.of("src/main/resources/data/saodg/dungeons/ruins_01.json"))).getAsJsonObject();
        var layoutJson = json.getAsJsonObject("layout");
        int cellSize = layoutJson.has("cell_size") ? layoutJson.get("cell_size").getAsInt() : 48;
        int lo = cellSize / 2 - 3, hi = lo + 5, edge = cellSize - 1;
        var sequence = new ArrayList<Layout.Kind>();
        json.getAsJsonObject("difficulties").getAsJsonObject(difficulty).getAsJsonArray("sequence")
                .forEach(v -> sequence.add(Layout.Kind.valueOf(v.getAsString().toUpperCase(Locale.ROOT))));
        List<LayoutGenerator.Template> pool = new ArrayList<>();
        for (var id : layoutJson.getAsJsonArray("room_pool")) {
            String roomId = id.getAsString();
            var room = JsonParser.parseString(Files.readString(Path.of("src/main/resources/data/saodg/rooms/" + roomId.substring(6) + ".json"))).getAsJsonObject();
            var ports = new ArrayList<Port>();
            room.getAsJsonArray("ports").forEach(value -> {
                var p = value.getAsJsonObject();
                var min = p.getAsJsonArray("min"); var max = p.getAsJsonArray("max");
                ports.add(new Port(p.get("id").getAsString(), new Point(min.get(0).getAsInt(), min.get(1).getAsInt(), min.get(2).getAsInt()),
                        new Point(max.get(0).getAsInt(), max.get(1).getAsInt(), max.get(2).getAsInt()), Facing.valueOf(p.get("facing").getAsString().toUpperCase(Locale.ROOT)), cellSize));
            });
            var rotations = new ArrayList<Integer>(); room.getAsJsonArray("rotations").forEach(angle -> rotations.add(angle.getAsInt() / 90));
            var footprint = room.getAsJsonArray("footprint");
            int width = footprint.get(0).getAsInt(), depth = footprint.get(1).getAsInt();
            Set<Cell> cells = new HashSet<>();
            if (room.has("cells")) {
                room.getAsJsonArray("cells").forEach(value -> cells.add(new Cell(value.getAsJsonArray().get(0).getAsInt(), value.getAsJsonArray().get(1).getAsInt())));
            } else {
                for (int x = 0; x < width; x++) { for (int z = 0; z < depth; z++) { cells.add(new Cell(x, z)); } }
            }
            var shape = new RoomShape(width, depth, cells, cellSize);
            int doorY = room.has("door_y") ? room.get("door_y").getAsInt() : 2;
            ports.forEach(port -> port.validate(shape, cellSize, room.getAsJsonArray("size").get(1).getAsInt(), doorY));
            // Match ContentCatalog: templates/markers keep authored Y, graph ports use Y2.
            var graphPorts = ports.stream().map(port -> new Port(port.id(), port.min().add(new Point(0, 2 - doorY, 0)),
                    port.max().add(new Point(0, 2 - doorY, 0)), port.facing(), cellSize)).toList();
            String portalPort = "";
            if (room.has("entry_mode") && room.get("entry_mode").getAsString().equals("portal")) {
                graphPorts = List.of(new Port("portal_arrival", new Point(lo, 2, 0), new Point(hi, 6, 0), Facing.NORTH, cellSize));
                portalPort = "portal_arrival";
            } else if (room.has("boss_portal")) {
                graphPorts = new ArrayList<>(graphPorts);
                graphPorts.add(new Port("boss_portal", new Point(lo, 2, edge), new Point(hi, 6, edge), Facing.SOUTH, cellSize));
                portalPort = "boss_portal";
            }
            pool.add(new LayoutGenerator.Template(roomId, Layout.Kind.valueOf(room.get("type").getAsString().toUpperCase(Locale.ROOT)),
                    shape, graphPorts, rotations, room.has("selection_priority") ? room.get("selection_priority").getAsInt() : 0, portalPort));
        }
        String expectedEntrance = pool.stream().filter(t -> t.kind() == Layout.Kind.ENTRANCE)
                .map(LayoutGenerator.Template::id).min(String::compareTo).orElseThrow();
        boolean hasMergedPool = pool.stream().anyMatch(t -> t.kind() != Layout.Kind.BOSS && t.shape().cells().size() > 1);
        var generator = new LayoutGenerator();
        for (long seed = 0; seed < 10000; seed++) {
            Layout layout = generator.generate(seed, "actual-dev-rooms", sequence, pool);
            layout.validate(6);
            assertEquals(cellSize + 1, layout.stride());
            assertEquals(sequence.size(), layout.rooms().size());
            assertEquals(LayoutGenerator.ENTRANCE_ORIGIN, layout.rooms().get(0).origin());
            assertEquals(0, layout.rooms().get(0).rotation());
            assertEquals(expectedEntrance, layout.rooms().get(0).definitionId());
            var route = BloodRoute.of(layout);
            for (int i = 1; i < route.rooms().size() - 1; i++) {
                int safe = route.rooms().get(i); if (layout.rooms().get(safe).kind() != Layout.Kind.SAFE) { continue; }
                int previousRoom = route.rooms().get(i - 1), nextRoom = route.rooms().get(i + 1);
                int entranceDoor = java.util.stream.IntStream.range(0, layout.links().size()).filter(index -> {
                    var link = layout.links().get(index); return link.a() == previousRoom && link.b() == safe || link.b() == previousRoom && link.a() == safe;
                }).findFirst().orElseThrow();
                int exitDoor = java.util.stream.IntStream.range(0, layout.links().size()).filter(index -> {
                    var link = layout.links().get(index); return link.a() == safe && link.b() == nextRoom || link.b() == safe && link.a() == nextRoom;
                }).findFirst().orElseThrow();
                assertFalse(route.locked(entranceDoor, Set.of())); assertTrue(route.locked(exitDoor, Set.of()));
                assertEquals(previousRoom, route.keySources().get(exitDoor));
            }
            assertTrue(route.rooms().stream().skip(1).limit(route.rooms().size() - 2)
                    .allMatch(index -> Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.SAFE).contains(layout.rooms().get(index).kind())));
            assertEquals(1, layout.links().stream().filter(link -> link.a() == 0 || link.b() == 0).count());
            assertTrue(layout.rooms().get(route.rooms().get(route.rooms().size() - 1)).origin().z() <= 1);
            assertEquals(1, route.rooms().stream().filter(index -> layout.rooms().get(index).kind() == Layout.Kind.SAFE).count());
            if (hasMergedPool) {
                assertTrue(route.rooms().stream().anyMatch(index -> layout.rooms().get(index).shape().cells().size() > 1), "Merged rooms must participate in the actual main route");
                int minimumLarge = Math.min(4, sequence.size() / 4);
                assertTrue(layout.rooms().stream().filter(room -> room.shape().cells().size() > 1).count() >= minimumLarge,
                        "Main and side routes must contain at least " + minimumLarge + " merged rooms, seed=" + seed);
            }
            for (var puzzle : layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.PUZZLE).toList()) {
                assertEquals(1, layout.links().stream().filter(link -> link.a() == puzzle.index() || link.b() == puzzle.index()).count(),
                        "Puzzle rooms must end a side branch, seed=" + seed);
                assertFalse(route.rooms().contains(puzzle.index()), "Puzzles cannot be mandatory passage rooms");
            }
            int blood = route.rooms().get(route.rooms().size() - 1);
            assertEquals(2, layout.links().stream().filter(link -> link.a() == blood || link.b() == blood).count());
            int firstBranch = route.rooms().size();
            assertTrue(layout.links().stream().anyMatch(link -> link.b() == firstBranch && route.rooms().contains(link.a())
                            && layout.rooms().get(link.a()).kind() != Layout.Kind.ENTRANCE && layout.rooms().get(link.a()).kind() != Layout.Kind.OUTPOST),
                    "The first branch must attach to an actual connectable main-route room before blood");
            Cell previousStep = null; int straight = 0;
            for (int i = 1; i < route.rooms().size(); i++) {
                int from = route.rooms().get(i - 1), to = route.rooms().get(i);
                var connection = layout.links().stream().filter(link -> link.a() == from && link.b() == to || link.b() == from && link.a() == to).findFirst().orElseThrow();
                var facing = Layout.port(layout.rooms().get(from), connection.a() == from ? connection.portA() : connection.portB()).facing();
                var step = new Cell(facing.dx, facing.dz); straight = step.equals(previousStep) ? straight + 1 : 1; previousStep = step;
                assertTrue(straight <= 3, "Main route cannot be a long straight strip");
            }
            for (int gate : route.keySources().keySet()) {
                var linksWithoutGate = new ArrayList<>(layout.links()); linksWithoutGate.remove(gate);
                assertFalse(new Layout(seed, layout.contentHash(), layout.rooms(), linksWithoutGate).reachable(true).contains(blood),
                        "Every wither door must be a bridge; no branch may provide an alternate path to blood");
            }
            int boss = layout.rooms().stream().filter(r -> r.kind() == Layout.Kind.BOSS).findFirst().orElseThrow().index();
            var arena = layout.rooms().get(boss);
            assertEquals(Layout.BOSS_ARENA_ORIGIN, arena.origin());
            var expectedArena = new HashSet<Cell>();
            arena.shape().cells().forEach(cell -> expectedArena.add(cell.add(Layout.BOSS_ARENA_ORIGIN)));
            assertEquals(expectedArena, arena.occupied());
            assertEquals(1, layout.links().stream().filter(Layout.Link::portal).count());
            assertTrue(layout.links().stream().filter(link -> link.a() == boss || link.b() == boss).allMatch(Layout.Link::portal));
            assertTrue(layout.rooms().stream().filter(room -> room.kind() != Layout.Kind.BOSS).flatMap(room -> room.occupied().stream())
                    .allMatch(cell -> cell.x() < 6 && cell.z() < 6 && cell.x() >= 0 && cell.z() >= 0));
            assertFalse(layout.reachable(false).contains(boss));
            assertEquals(sequence.size(), layout.reachable(true).size());
        }
    }

    @Test
    void identicalSeedAndCanonicalInputHaveIdenticalGraph() {
        List<LayoutGenerator.Template> pool = new ArrayList<>();
        for (Layout.Kind kind : Layout.Kind.values()) { pool.add(new LayoutGenerator.Template(kind.name(), kind, SINGLE, PORTS, List.of(0, 1, 2, 3))); }
        var generator = new LayoutGenerator();
        List<Layout.Kind> sequence = List.of(Layout.Kind.ENTRANCE, Layout.Kind.COMBAT, Layout.Kind.SAFE, Layout.Kind.OUTPOST, Layout.Kind.BOSS);
        Layout expected = generator.generate(875143L, "v1", sequence, pool);
        Collections.reverse(pool);
        assertEquals(expected, generator.generate(875143L, "v1", sequence, pool));
        assertNotEquals(expected, generator.generate(875143L, "v2", sequence, pool));
    }

    @Test
    void sparseShapeRotatesMarkersAndHolesTogether() {
        RoomShape shape = new RoomShape(2, 2, Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(0, 1)));
        assertEquals(shape, shape.rotate(4));
        assertEquals(Set.of(new Cell(1, 0), new Cell(1, 1), new Cell(0, 0)), shape.rotate(1).cells());
        RoomShape rotated = shape;
        Point marker = new Point(4, 2, 6);
        for (int turn = 0; turn < 4; turn++) {
            marker = rotated.rotatePoint(marker, 1, 48); rotated = rotated.rotate(1);
        }
        assertEquals(new Point(4, 2, 6), marker);
        assertFalse(shape.contains(new Point(60, 2, 60), 48, 24));
        Port concave = new Port("concave", new Point(47, 2, 69), new Point(47, 6, 74), Facing.EAST);
        assertDoesNotThrow(() -> concave.validate(shape, 48, 24));
        for (int turn = 0; turn < 4; turn++) { concave.rotate(shape, turn, 48).validate(shape.rotate(turn), 48, 24); }
    }

    @Test
    void standardPortIntervalsAlignAfterAllRotations() {
        for (Port port : PORTS) {
            for (int rotation = 0; rotation < 4; rotation++) { port.rotate(SINGLE, rotation, 48).validate(SINGLE.rotate(rotation), 48, 24); }
        }
        assertEquals(PORTS.get(2).min(), PORTS.get(1).rotate(SINGLE, 1, 48).min());
    }

    @Test
    void disconnectedShapesAndInternalPortsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new RoomShape(2, 2, Set.of(new Cell(0, 0), new Cell(1, 1))));
        RoomShape rectangle = new RoomShape(2, 1, Set.of(new Cell(0, 0), new Cell(1, 0)));
        assertThrows(IllegalArgumentException.class, () -> PORTS.get(1).validate(rectangle, 48, 24));
    }

    @Test
    void exhaustedAttemptsFailExplicitly() {
        var pool = List.of(new LayoutGenerator.Template("entrance", Layout.Kind.ENTRANCE, SINGLE, List.of(PORTS.get(0)), List.of(0)));
        assertThrows(IllegalStateException.class, () -> new LayoutGenerator().generate(1, "invalid", List.of(Layout.Kind.ENTRANCE,
                Layout.Kind.OUTPOST, Layout.Kind.BOSS), pool));
    }
}
