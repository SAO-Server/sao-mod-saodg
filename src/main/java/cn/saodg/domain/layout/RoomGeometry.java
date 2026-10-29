package cn.saodg.domain.layout;

/** Template coordinates remain 48 blocks; world cells reserve one extra connector block. */
public final class RoomGeometry {
    public static final int TEMPLATE_SIZE = 48;
    public static final int CELL_STRIDE = 49;

    public static int expand(int coordinate) {
        return Math.floorDiv(coordinate, TEMPLATE_SIZE) * CELL_STRIDE + Math.floorMod(coordinate, TEMPLATE_SIZE);
    }
    public static Point expand(Point point) { return new Point(expand(point.x()), point.y(), expand(point.z())); }
    public static Port port(Port template) {
        return new Port(template.id(), expand(template.min()), expand(template.max()), template.facing());
    }
    public static Port doorway(Port template, boolean portal) {
        Port physical = port(template);
        if (portal) { return physical; }
        Point shift = new Point(template.facing().dx, 0, template.facing().dz);
        return new Port(physical.id(), physical.min().add(shift), physical.max().add(shift), physical.facing());
    }
    private RoomGeometry() {}
}
