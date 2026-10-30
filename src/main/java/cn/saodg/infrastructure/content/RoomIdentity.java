package cn.saodg.infrastructure.content;

import cn.saodg.domain.layout.Facing;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Port;
import cn.saodg.domain.layout.RoomShape;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Optional authoring identity; gameplay kind and geometry remain authoritative. */
public record RoomIdentity(String displayName, List<Integer> catalogIds, String source,
                           String shape, String theme, String connections) {
    public RoomIdentity {
        catalogIds = List.copyOf(catalogIds);
        if (!displayName.matches("room\\.saodg\\.[a-z0-9_.-]{1,240}") || catalogIds.size() > 16
                || new HashSet<>(catalogIds).size() != catalogIds.size() || catalogIds.stream().anyMatch(id -> id < 1 || id > 99999)
                || !source.matches("[a-z0-9_/-]{1,240}") || source.startsWith("/") || source.endsWith("/") || source.contains("//")
                || !Set.of("single", "line_2", "line_3", "line_4", "square", "l", "t", "cross").contains(shape)
                || !Set.of("forge", "tomb", "archive", "waterworks", "garden", "sacred", "guild", "crystal", "ruins", "runes").contains(theme)
                || !Set.of("dead_end", "straight", "corner", "junction", "portal").contains(connections)) {
            throw new IllegalArgumentException("invalid room identity");
        }
    }

    public static RoomIdentity parse(JsonObject room, RoomShape shape, List<Port> ports) {
        if (!room.has("identity")) { return null; }
        var json = room.getAsJsonObject("identity");
        if (!json.keySet().equals(Set.of("display_name", "catalog_ids", "source", "shape", "theme", "connections"))) {
            throw new IllegalArgumentException("room identity requires name, catalog_ids, source, shape, theme and connections");
        }
        var ids = new ArrayList<Integer>();
        for (var value : json.getAsJsonArray("catalog_ids")) { ids.add(value.getAsBigDecimal().intValueExact()); }
        var result = new RoomIdentity(json.get("display_name").getAsString(), ids, json.get("source").getAsString(),
                json.get("shape").getAsString(), json.get("theme").getAsString(), json.get("connections").getAsString());
        String expected = shapeOf(shape);
        var facings = new HashSet<Facing>(); ports.forEach(port -> facings.add(port.facing()));
        String connection = ports.isEmpty() ? "portal" : ports.size() == 1 ? "dead_end" : ports.size() == 2
                ? facings.equals(Set.of(Facing.NORTH, Facing.SOUTH)) || facings.equals(Set.of(Facing.EAST, Facing.WEST)) ? "straight" : "corner" : "junction";
        if (!result.shape().equals(expected) || !result.connections().equals(connection)) {
            throw new IllegalArgumentException("room identity does not match its actual footprint/ports");
        }
        return result;
    }

    public static String shapeOf(RoomShape shape) {
        int count = shape.cells().size();
        if (shape.width() == 1 && shape.depth() == 1 && count == 1) { return "single"; }
        if ((shape.width() == 1 || shape.depth() == 1) && count == shape.width() * shape.depth() && count >= 2 && count <= 4) { return "line_" + count; }
        if (shape.width() == 2 && shape.depth() == 2 && count == 4) { return "square"; }
        if (shape.width() == 2 && shape.depth() == 2 && count == 3) { return "l"; }
        if (shape.width() == 3 && shape.depth() == 3 && shape.cells().equals(Set.of(new Cell(1, 0), new Cell(0, 1), new Cell(1, 1), new Cell(2, 1), new Cell(1, 2)))) { return "cross"; }
        for (int turn = 0; turn < 4; turn++) {
            var rotated = shape.rotate(turn);
            if (rotated.width() == 3 && rotated.depth() == 2 && rotated.cells().equals(Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0), new Cell(1, 1)))) { return "t"; }
        }
        throw new IllegalArgumentException("unsupported classified room shape");
    }

    public boolean matches(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        return shape.equals(normalized) || theme.equals(normalized) || connections.equals(normalized)
                || normalized.matches("[0-9]{1,5}") && catalogIds.contains(Integer.parseInt(normalized));
    }
}
