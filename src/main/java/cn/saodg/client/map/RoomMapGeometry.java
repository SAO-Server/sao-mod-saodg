package cn.saodg.client.map;

import cn.saodg.domain.layout.Cell;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Pure pixel geometry: only outer edges receive a margin; merged cells share an unbroken interior. */
public record RoomMapGeometry(List<Rect> fills, List<Rect> borders, Cell label) {
    public record Rect(int x0, int y0, int x1, int y1) {}
    public static RoomMapGeometry of(Set<Cell> cells, int size) {
        if (cells.isEmpty() || cells.size() > 36 || size < 4 || size > 64 || cells.stream().anyMatch(cell -> cell.x() < 0 || cell.z() < 0 || cell.x() > 5 || cell.z() > 5)) {
            throw new IllegalArgumentException("invalid map geometry");
        }
        var fills = new ArrayList<Rect>(); var borders = new ArrayList<Rect>();
        for (var cell : cells) {
            boolean west = cells.contains(cell.add(-1, 0)), east = cells.contains(cell.add(1, 0));
            boolean north = cells.contains(cell.add(0, -1)), south = cells.contains(cell.add(0, 1));
            int x0 = cell.x() * size + (west ? 0 : 1), x1 = (cell.x() + 1) * size - (east ? 0 : 1);
            int y0 = cell.z() * size + (north ? 0 : 1), y1 = (cell.z() + 1) * size - (south ? 0 : 1);
            fills.add(new Rect(x0, y0, x1, y1));
            if (!west) { borders.add(new Rect(x0, y0, x0 + 1, y1)); }
            if (!east) { borders.add(new Rect(x1 - 1, y0, x1, y1)); }
            if (!north) { borders.add(new Rect(x0, y0, x1, y0 + 1)); }
            if (!south) { borders.add(new Rect(x0, y1 - 1, x1, y1)); }
        }
        double cx = cells.stream().mapToInt(Cell::x).average().orElseThrow(), cy = cells.stream().mapToInt(Cell::z).average().orElseThrow();
        var label = cells.stream().min(Comparator.comparingDouble((Cell cell) -> Math.pow(cell.x() - cx, 2) + Math.pow(cell.z() - cy, 2)).thenComparingInt(Cell::x).thenComparingInt(Cell::z)).orElseThrow();
        return new RoomMapGeometry(List.copyOf(fills), List.copyOf(borders), label);
    }
}
