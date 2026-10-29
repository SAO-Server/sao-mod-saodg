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
    private MapVisibility() {}
}
