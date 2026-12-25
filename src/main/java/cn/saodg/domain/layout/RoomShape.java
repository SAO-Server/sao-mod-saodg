package cn.saodg.domain.layout;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Sparse footprints and all local markers share one clockwise, normalized transform. */
public record RoomShape(int width, int depth, Set<Cell> cells, int cellSize) {
    public RoomShape(int width, int depth, Set<Cell> cells) { this(width, depth, cells, 48); }
    public int stride() { return cellSize + 1; }

    public RoomShape {
        if (cellSize != 32 && cellSize != 48) { throw new IllegalArgumentException("unsupported cell size"); }
        cells = Set.copyOf(cells);
        if (width < 1 || depth < 1 || width > 6 || depth > 6 || cells.isEmpty()) {
            throw new IllegalArgumentException("footprint must fit a 6x6 grid");
        }
        for (Cell cell : cells) {
            if (cell.x() < 0 || cell.z() < 0 || cell.x() >= width || cell.z() >= depth) {
                throw new IllegalArgumentException("cell outside footprint");
            }
        }
        Set<Cell> reached = new HashSet<>();
        ArrayDeque<Cell> queue = new ArrayDeque<>();
        queue.add(cells.iterator().next());
        while (!queue.isEmpty()) {
            Cell current = queue.remove();
            if (!reached.add(current)) { continue; }
            for (Facing direction : Facing.values()) {
                Cell neighbor = current.add(direction.dx, direction.dz);
                if (cells.contains(neighbor) && !reached.contains(neighbor)) { queue.add(neighbor); }
            }
        }
        if (reached.size() != cells.size()) { throw new IllegalArgumentException("disconnected footprint"); }
    }

    public RoomShape rotate(int turns) {
        int normalized = Math.floorMod(turns, 4);
        Set<Cell> rotated = new HashSet<>();
        for (Cell cell : cells) {
            Point point = rotatePoint(new Point(cell.x(), 0, cell.z()), normalized, 1);
            rotated.add(new Cell(point.x(), point.z()));
        }
        return new RoomShape(normalized % 2 == 0 ? width : depth,
                normalized % 2 == 0 ? depth : width, rotated, cellSize);
    }

    public Point rotatePoint(Point point, int turns, int cellSize) {
        int x = point.x(), z = point.z(), w = width * cellSize, d = depth * cellSize;
        for (int i = 0; i < Math.floorMod(turns, 4); i++) {
            int nextX = d - 1 - z;
            z = x;
            x = nextX;
            int oldWidth = w;
            w = d;
            d = oldWidth;
        }
        return new Point(x, point.y(), z);
    }

    public boolean contains(Point point, int cellSize, int height) {
        return point.x() >= 0 && point.y() >= 0 && point.z() >= 0 && point.y() < height
                && cells.contains(new Cell(point.x() / cellSize, point.z() / cellSize));
    }
}
