package cn.saodg.domain.exploration;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.RoomGeometry;

/** Public next-step guidance only; never reveals puzzle answers or undiscovered coordinates. */
public final class RoomGuidance {
    /** Room guidance is limited to the spawn doorway and puzzle rooms; secrets use their own clue markers. */
    public static boolean hasRoomGuide(Layout.Kind kind) {
        return kind == Layout.Kind.ENTRANCE || kind == Layout.Kind.PUZZLE;
    }

    /**
     * The centre of the entrance room's open doorway into the dungeon. Keeping this pure makes the marker
     * independent of entity state and lets the spawn guidance follow the generated connection.
     */
    public static Point entranceDoor(Layout layout) {
        var entrance = layout.rooms().get(0);
        var link = layout.links().stream()
                .filter(candidate -> candidate.a() == entrance.index() || candidate.b() == entrance.index())
                .findFirst().orElseThrow(() -> new IllegalStateException("entrance has no connection"));
        String portId = link.a() == entrance.index() ? link.portA() : link.portB();
        var port = RoomGeometry.doorway(Layout.port(entrance, portId), link.portal());
        return new Point(
                (port.min().x() + port.max().x()) / 2,
                port.min().y() + 1,
                (port.min().z() + port.max().z()) / 2);
    }

    public static String next(Layout.Kind kind, boolean cleared, boolean requiredEvent, boolean bossReady, boolean math) {
        if (requiredEvent) { return "saodg.room.guide.event"; }
        if (kind == Layout.Kind.OUTPOST && cleared && bossReady) { return "saodg.room.guide.portal"; }
        if (kind == Layout.Kind.ENTRANCE) { return "saodg.room.guide.entrance"; }
        if (kind == Layout.Kind.SAFE) { return "saodg.room.guide.safe"; }
        if (cleared) { return "saodg.room.guide.cleared"; }
        return switch (kind) {
            case COMBAT -> "saodg.room.guide.combat";
            case ELITE -> "saodg.room.guide.elite";
            case PUZZLE -> math ? "saodg.room.guide.math" : "saodg.room.guide.puzzle";
            case OUTPOST -> "saodg.room.guide.outpost";
            case BOSS -> "saodg.room.guide.boss";
            default -> "saodg.room.guide.entrance";
        };
    }
    private RoomGuidance() {}
}
