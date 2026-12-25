package cn.saodg.domain.layout;

/** Legacy template coordinates remain 48 blocks; world cells reserve one extra connector block. */
public final class RoomGeometry {
    public static final int TEMPLATE_SIZE = 48;
    public static final int CELL_STRIDE = 49;

    public static int expand(int coordinate) { return expand(coordinate, TEMPLATE_SIZE); }
    public static int expand(int coordinate, int size) {
        return Math.floorDiv(coordinate, size) * (size + 1) + Math.floorMod(coordinate, size);
    }
    public static Point expand(Point point) { return expand(point, TEMPLATE_SIZE); }
    public static Point expand(Point point, int size) { return new Point(expand(point.x(), size), point.y(), expand(point.z(), size)); }
    /** Extend an authored edge through the inserted gap inside the same logical room. */
    public static java.util.List<Point> internalSeamOffsets(RoomShape shape, Point rotated) {
        int x = Math.floorDiv(rotated.x(), shape.cellSize()), z = Math.floorDiv(rotated.z(), shape.cellSize());
        boolean east = Math.floorMod(rotated.x(), shape.cellSize()) == shape.cellSize() - 1 && shape.cells().contains(new Cell(x + 1, z));
        boolean south = Math.floorMod(rotated.z(), shape.cellSize()) == shape.cellSize() - 1 && shape.cells().contains(new Cell(x, z + 1));
        if (east && south) { return java.util.List.of(new Point(1, 0, 0), new Point(0, 0, 1), new Point(1, 0, 1)); }
        if (east) { return java.util.List.of(new Point(1, 0, 0)); }
        if (south) { return java.util.List.of(new Point(0, 0, 1)); }
        return java.util.List.of();
    }
    public static Port port(Port template) {
        return new Port(template.id(), expand(template.min(), template.cellSize()), expand(template.max(), template.cellSize()), template.facing(), template.cellSize());
    }
    public static Port doorway(Port template, boolean portal) {
        Port physical = port(template);
        if (portal) { return physical; }
        Point shift = new Point(template.facing().dx, 0, template.facing().dz);
        return new Port(physical.id(), physical.min().add(shift), physical.max().add(shift), physical.facing(), template.cellSize());
    }
    private RoomGeometry() {}
}
