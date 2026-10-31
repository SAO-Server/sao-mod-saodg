import cn.saodg.domain.layout.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

/** Developer-only sample exporter. Uses the compiled production generator, not a second implementation. */
public final class ExportLayoutSamples {
    public static void main(String[] arguments) throws Exception {
        Path root = Path.of("").toAbsolutePath(); Path data = root.resolve("src/main/resources/data/saodg");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        var properties = new Properties(); try (var reader = Files.newBufferedReader(root.resolve("gradle.properties"))) { properties.load(reader); }
        var definition = JsonParser.parseString(Files.readString(data.resolve("dungeons/ruins_01.json"))).getAsJsonObject();
        var pool = new ArrayList<LayoutGenerator.Template>();
        for (var idValue : definition.getAsJsonObject("layout").getAsJsonArray("room_pool")) {
            String id = idValue.getAsString(); if (!id.startsWith("saodg:")) { throw new IllegalArgumentException("Only this project's own sample assets are supported"); }
            var room = JsonParser.parseString(Files.readString(data.resolve("rooms/" + id.substring(6) + ".json"))).getAsJsonObject();
            var footprint = room.getAsJsonArray("footprint"); int width = footprint.get(0).getAsInt(), depth = footprint.get(1).getAsInt();
            var cells = new HashSet<Cell>();
            if (room.has("cells")) { room.getAsJsonArray("cells").forEach(value -> cells.add(new Cell(value.getAsJsonArray().get(0).getAsInt(), value.getAsJsonArray().get(1).getAsInt()))); }
            else { for (int x = 0; x < width; x++) { for (int z = 0; z < depth; z++) { cells.add(new Cell(x, z)); } } }
            var ports = new ArrayList<Port>();
            for (var value : room.getAsJsonArray("ports")) {
                var port = value.getAsJsonObject();
                ports.add(new Port(port.get("id").getAsString(), point(port.getAsJsonArray("min")), point(port.getAsJsonArray("max")), Facing.valueOf(port.get("facing").getAsString().toUpperCase(Locale.ROOT))));
            }
            var rotations = new ArrayList<Integer>(); room.getAsJsonArray("rotations").forEach(value -> rotations.add(value.getAsInt() / 90));
            pool.add(new LayoutGenerator.Template(id, Layout.Kind.valueOf(room.get("type").getAsString().toUpperCase(Locale.ROOT)), new RoomShape(width, depth, cells), ports, rotations));
        }
        var samples = new JsonArray();
        long[] seeds = arguments.length == 0 ? new long[] {0, 1} : new long[] {Long.parseLong(arguments[0])};
        for (String difficulty : List.of("trial", "standard", "elite")) {
            var sequence = new ArrayList<Layout.Kind>(); definition.getAsJsonObject("difficulties").getAsJsonObject(difficulty).getAsJsonArray("sequence")
                    .forEach(value -> sequence.add(Layout.Kind.valueOf(value.getAsString().toUpperCase(Locale.ROOT))));
            for (long seed : seeds) {
                var layout = new LayoutGenerator().generate(seed, definition.get("content_version").getAsString(), sequence, pool); layout.validate(6);
                var sample = new JsonObject(); sample.addProperty("version", properties.getProperty("mod_version")); sample.addProperty("difficulty", difficulty);
                sample.add("layout", gson.toJsonTree(layout)); sample.add("route", gson.toJsonTree(BloodRoute.of(layout)));
                var map = new JsonObject(); layout.rooms().stream().filter(room -> room.kind() != Layout.Kind.BOSS || !room.origin().equals(Layout.BOSS_ARENA_ORIGIN))
                        .forEach(room -> map.add(Integer.toString(room.index()), gson.toJsonTree(cn.saodg.client.map.RoomMapGeometry.of(room.occupied(), 46))));
                sample.add("map", map); samples.add(sample);
            }
        }
        Path output = root.resolve("build/layout-samples"); Files.createDirectories(output);
        var file = output.resolve(arguments.length == 0 ? "layouts.json" : "actual-layouts.json");
        Files.writeString(file, gson.toJson(samples)); System.out.println(file);
    }
    private static Point point(JsonArray value) { return new Point(value.get(0).getAsInt(), value.get(1).getAsInt(), value.get(2).getAsInt()); }
}
