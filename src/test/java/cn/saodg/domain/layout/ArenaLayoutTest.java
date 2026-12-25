package cn.saodg.domain.layout;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ArenaLayoutTest {
    private static final Path DATA = Path.of("src/main/resources/data/saodg");

    @Test void everyDifficultyKeepsFixedRoomsReservedPortalAndFourCellBossIsolation() throws Exception {
        var dungeon = json(DATA.resolve("dungeons/ruins_01.json"));
        int cellSize = dungeon.getAsJsonObject("layout").has("cell_size")
                ? dungeon.getAsJsonObject("layout").get("cell_size").getAsInt() : 48;
        int stride = cellSize + 1;
        var pool = pool(dungeon, cellSize);
        var used = new HashSet<String>();
        var safePool = pool.stream().filter(t -> t.kind() == Layout.Kind.SAFE).map(LayoutGenerator.Template::id).collect(java.util.stream.Collectors.toSet());
        var outpostPool = pool.stream().filter(t -> t.kind() == Layout.Kind.OUTPOST).map(LayoutGenerator.Template::id).collect(java.util.stream.Collectors.toSet());
        boolean hasMergedPool = pool.stream().anyMatch(t -> t.kind() != Layout.Kind.BOSS && t.shape().cells().size() > 1);
        for (var difficulty : dungeon.getAsJsonObject("difficulties").entrySet()) {
            var sequence = new ArrayList<Layout.Kind>();
            difficulty.getValue().getAsJsonObject().getAsJsonArray("sequence").forEach(value -> sequence.add(Layout.Kind.valueOf(value.getAsString().toUpperCase(Locale.ROOT))));
            for (long seed = 0; seed < 512; seed++) {
                Layout layout;
                try { layout = new LayoutGenerator().generate(seed, "arena-fixture", sequence, pool); }
                catch (IllegalStateException error) { throw new IllegalStateException(difficulty.getKey() + " seed=" + seed, error); }
                layout.validate(6);
                assertEquals(stride, layout.stride());
                var boss = layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow(); used.add(boss.definitionId());
                assertEquals(cellSize == 32 ? 1 : 4, boss.occupied().size());
                assertTrue(boss.occupied().stream().allMatch(Layout::reservedArenaCell));
                assertTrue(boss.occupied().stream().allMatch(cell -> cell.x() * stride + cellSize < 512 && cell.z() * stride + cellSize < 512));
                var safe = layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.SAFE).toList();
                assertEquals(1, safe.size()); assertTrue(safePool.contains(safe.get(0).definitionId()));
                var blood = layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
                assertTrue(outpostPool.contains(blood.definitionId()));
                var route = BloodRoute.of(layout); assertTrue(route.rooms().contains(safe.get(0).index()));
                if (hasMergedPool) {
                    assertTrue(route.rooms().stream().map(layout.rooms()::get).anyMatch(room -> room.shape().cells().size() > 1), "The spine must retain a merged room");
                    assertTrue(layout.rooms().stream().filter(room -> room.kind() != Layout.Kind.BOSS && room.shape().cells().size() > 1).count() >= Math.min(4, sequence.size() / 4), "Boss footprint does not count toward the exploration large-room quota");
                }
                if (seed == 0 || seed == 8 || seed == 33) {
                    var reversed = new ArrayList<>(pool); Collections.reverse(reversed);
                    assertEquals(layout, new LayoutGenerator().generate(seed, "arena-fixture", sequence, reversed), "Search and rewind must stay independent of resource discovery order");
                }
                assertFalse(layout.reachable(false).contains(boss.index())); assertTrue(layout.reachable(true).contains(boss.index()));
                var transition = layout.links().stream().filter(Layout.Link::portal).findFirst().orElseThrow();
                assertEquals("boss_portal", transition.a() == blood.index() ? transition.portA() : transition.portB());
                assertTrue(layout.links().stream().filter(link -> !link.portal()).noneMatch(link -> link.portA().equals("boss_portal") || link.portB().equals("boss_portal")));
            }
        }
        assertEquals(Set.of("saodg:subterranean/abyssal-crypt", "saodg:subterranean/monolith-well",
                "saodg:subterranean/sovereign-throne", "saodg:subterranean/eldritch-rift"), used);
    }

    @Test void arenaReservationRejectsRectanglesAndSparseFootprints() {
        assertTrue(Layout.supportedArenaShape(new RoomShape(1, 1, Set.of(new Cell(0, 0)))));
        assertTrue(Layout.supportedArenaShape(new RoomShape(2, 2, Set.of(new Cell(0, 0), new Cell(0, 1), new Cell(1, 0), new Cell(1, 1)))));
        assertFalse(Layout.supportedArenaShape(new RoomShape(2, 1, Set.of(new Cell(0, 0), new Cell(1, 0)))));
        assertFalse(Layout.supportedArenaShape(new RoomShape(2, 2, Set.of(new Cell(0, 0), new Cell(0, 1), new Cell(1, 0)))));
        assertFalse(Layout.reservedArenaCell(new Cell(10, 2))); assertFalse(Layout.reservedArenaCell(new Cell(8, 4)));
    }

    private static JsonObject json(Path path) throws Exception { return JsonParser.parseString(Files.readString(path)).getAsJsonObject(); }
    private static Point point(com.google.gson.JsonArray value) { return new Point(value.get(0).getAsInt(), value.get(1).getAsInt(), value.get(2).getAsInt()); }
    private static List<LayoutGenerator.Template> pool(JsonObject dungeon) throws Exception {
        int cellSize = dungeon.getAsJsonObject("layout").has("cell_size")
                ? dungeon.getAsJsonObject("layout").get("cell_size").getAsInt() : 48;
        return pool(dungeon, cellSize);
    }
    private static List<LayoutGenerator.Template> pool(JsonObject dungeon, int cellSize) throws Exception {
        int lo = cellSize / 2 - 3, hi = lo + 5, edge = cellSize - 1;
        var result = new ArrayList<LayoutGenerator.Template>();
        for (var entry : dungeon.getAsJsonObject("layout").getAsJsonArray("room_pool")) {
            String id = entry.getAsString(); var room = json(DATA.resolve("rooms/" + id.substring(6) + ".json"));
            int doorY = room.has("door_y") ? room.get("door_y").getAsInt() : 2;
            var ports = new ArrayList<Port>();
            room.getAsJsonArray("ports").forEach(value -> {
                var p = value.getAsJsonObject(); ports.add(new Port(p.get("id").getAsString(), point(p.getAsJsonArray("min")).add(new Point(0, 2 - doorY, 0)),
                        point(p.getAsJsonArray("max")).add(new Point(0, 2 - doorY, 0)), Facing.valueOf(p.get("facing").getAsString().toUpperCase(Locale.ROOT)), cellSize));
            });
            String portal = room.has("entry_mode") ? "portal_arrival" : room.has("boss_portal") ? "boss_portal" : "";
            if (!portal.isEmpty()) { ports.add(new Port(portal, new Point(lo, 2, portal.equals("boss_portal") ? edge : 0), new Point(hi, 6, portal.equals("boss_portal") ? edge : 0), portal.equals("boss_portal") ? Facing.SOUTH : Facing.NORTH, cellSize)); }
            int width = room.getAsJsonArray("footprint").get(0).getAsInt(), depth = room.getAsJsonArray("footprint").get(1).getAsInt();
            var cells = new HashSet<Cell>();
            if (room.has("cells")) { room.getAsJsonArray("cells").forEach(c -> cells.add(new Cell(c.getAsJsonArray().get(0).getAsInt(), c.getAsJsonArray().get(1).getAsInt()))); }
            else { for (int x = 0; x < width; x++) { for (int z = 0; z < depth; z++) { cells.add(new Cell(x, z)); } } }
            var rotations = new ArrayList<Integer>(); room.getAsJsonArray("rotations").forEach(r -> rotations.add(r.getAsInt() / 90));
            result.add(new LayoutGenerator.Template(id, Layout.Kind.valueOf(room.get("type").getAsString().toUpperCase(Locale.ROOT)), new RoomShape(width, depth, cells, cellSize), ports, rotations,
                    room.has("selection_priority") ? room.get("selection_priority").getAsInt() : 0, portal));
        }
        return result;
    }
}
