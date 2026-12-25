package cn.saodg.domain.layout;

import java.util.HashSet;
import java.util.Set;

/** A single graph step beyond discovered rooms, never a recursive reveal or a walk into the detached arena. */
public final class MapVisibility {
    public static Set<Integer> visible(Layout layout, Set<Integer> discovered) {
        Set<Integer> visible = new HashSet<>(discovered);
        for (var link : layout.links()) {
            if (link.portal()) { continue; }
            if (discovered.contains(link.a())) { visible.add(link.b()); }
            if (discovered.contains(link.b())) { visible.add(link.a()); }
        }
        return Set.copyOf(visible);
    }
    /** Unknown rooms expose only the cell touching a discovered doorway, not their real footprint. */
    public static Cell outlineCell(Layout layout, int room, Set<Integer> discovered) {
        for (var link : layout.links()) {
            if (link.portal()) { continue; }
            if (link.a() == room && discovered.contains(link.b())) { return portCell(layout, room, link.portA()); }
            if (link.b() == room && discovered.contains(link.a())) { return portCell(layout, room, link.portB()); }
        }
        throw new IllegalArgumentException("outline requires a discovered neighbor");
    }
    public static Cell portCell(Layout layout, int room, String portId) {
        var placed = layout.rooms().get(room); var port = Layout.port(placed, portId);
        return placed.origin().add(Math.floorDiv(port.min().x(), placed.shape().cellSize()), Math.floorDiv(port.min().z(), placed.shape().cellSize()));
    }
    private MapVisibility() {}
}
