package cn.saodg.domain.layout;

import java.util.List;

/** A single-entry blood room keeps its interior portal centered opposite that entry. */
public final class PortalAlignment {
    public static void validate(Port entrance, Facing portalFacing, List<Point> cells) {
        if (cells.isEmpty() || entrance.facing().opposite() != portalFacing) { throw new IllegalArgumentException("portal must face opposite the room entrance"); }
        boolean alongZ = portalFacing.dx == 0;
        int plane = axis(cells.get(0), alongZ);
        int low = cells.stream().mapToInt(point -> tangent(point, alongZ)).min().orElseThrow();
        int high = cells.stream().mapToInt(point -> tangent(point, alongZ)).max().orElseThrow();
        int forward = alongZ ? portalFacing.dz : portalFacing.dx;
        if (cells.stream().anyMatch(point -> axis(point, alongZ) != plane)
                || low + high != tangent(entrance.min(), alongZ) + tangent(entrance.max(), alongZ)
                || (plane - axis(entrance.min(), alongZ)) * forward <= 0) {
            throw new IllegalArgumentException("portal must lie on the entrance centerline across the room");
        }
    }
    private static int axis(Point point, boolean alongZ) { return alongZ ? point.z() : point.x(); }
    private static int tangent(Point point, boolean alongZ) { return alongZ ? point.x() : point.z(); }
    private PortalAlignment() {}
}
