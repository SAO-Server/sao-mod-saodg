package cn.saodg.domain.layout;

import java.util.Objects;

public record Port(String id, Point min, Point max, Facing facing) {
    public Port {
        Objects.requireNonNull(id);
        Objects.requireNonNull(facing);
        if (id.isBlank() || min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
            throw new IllegalArgumentException("invalid port interval");
        }
    }

    public Port rotate(RoomShape shape, int turns, int cellSize) {
        Point a = shape.rotatePoint(min, turns, cellSize);
        Point b = shape.rotatePoint(max, turns, cellSize);
        return new Port(id, new Point(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z())),
                new Point(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z())), facing.rotate(turns));
    }

    public void validate(RoomShape shape, int size, int height) {
        if (!shape.contains(min, size, height) || !shape.contains(max, size, height)
                || min.y() != 2 || max.y() != 6) {
            throw new IllegalArgumentException("port must lie in occupied cells at Y=2..6");
        }
        boolean eastWest = facing == Facing.EAST || facing == Facing.WEST;
        int axis = eastWest ? min.x() : min.z();
        int tangent = eastWest ? min.z() : min.x();
        int endTangent = eastWest ? max.z() : max.x();
        int expectedEdge = facing == Facing.EAST || facing == Facing.SOUTH ? size - 1 : 0;
        if ((eastWest ? max.x() : max.z()) != axis || Math.floorMod(axis, size) != expectedEdge
                || Math.floorMod(tangent, size) != 21 || endTangent != tangent + 5) {
            throw new IllegalArgumentException("port must be centered 6x5 on a cell boundary");
        }
        Cell inside = new Cell(min.x() / size, min.z() / size);
        if (shape.cells().contains(inside.add(facing.dx, facing.dz))) {
            throw new IllegalArgumentException("port cannot join two cells of the same logical room");
        }
    }
}
