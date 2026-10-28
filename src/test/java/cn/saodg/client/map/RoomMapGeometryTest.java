package cn.saodg.client.map;

import cn.saodg.domain.layout.Cell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class RoomMapGeometryTest {
    private static Set<Cell> pixels(RoomMapGeometry shape) {
        var pixels = new HashSet<Cell>();
        for (var rect : shape.fills()) { for (int x = rect.x0(); x < rect.x1(); x++) { for (int y = rect.y0(); y < rect.y1(); y++) { pixels.add(new Cell(x, y)); } } }
        return pixels;
    }
    @ParameterizedTest @ValueSource(ints = {14, 32})
    void mergedSquareHasNoInternalSeamsAtHudAndPanelScale(int size) {
        var shape = RoomMapGeometry.of(Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(0, 1), new Cell(1, 1)), size);
        var pixels = pixels(shape); assertTrue(pixels.contains(new Cell(size, size)));
        assertTrue(pixels.contains(new Cell(size, size / 2)));
        assertTrue(shape.borders().stream().noneMatch(rect -> rect.x0() <= size && rect.x1() > size && rect.y0() <= size / 2 && rect.y1() > size / 2));
        assertTrue(pixels.stream().anyMatch(pixel -> pixel.x() > size));
    }
    static Stream<Set<Cell>> shapes() {
        return Stream.of(Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(0, 1)),
                Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0), new Cell(1, 1)),
                Set.of(new Cell(1, 0), new Cell(0, 1), new Cell(1, 1), new Cell(2, 1), new Cell(1, 2)));
    }
    @ParameterizedTest @MethodSource("shapes")
    void sparseMergedRoomIsOneConnectedPixelRegionAndPreservesItsMissingCells(Set<Cell> cells) {
        var shape = RoomMapGeometry.of(cells, 14); var pixels = pixels(shape); var reached = new HashSet<Cell>(); var queue = new ArrayDeque<Cell>(); queue.add(pixels.iterator().next());
        while (!queue.isEmpty()) { var cell = queue.remove(); if (!reached.add(cell)) { continue; }
            for (var step : List.of(new Cell(1, 0), new Cell(-1, 0), new Cell(0, 1), new Cell(0, -1))) {
                var next = cell.add(step); if (pixels.contains(next) && !reached.contains(next)) { queue.add(next); }
            }
        }
        assertEquals(pixels, reached); assertTrue(cells.contains(shape.label()));
        assertTrue(pixels.stream().allMatch(pixel -> cells.contains(new Cell(pixel.x() / 14, pixel.z() / 14))));
    }
    @Test void adjacentDifferentRoomsKeepTheirBoundaryInsteadOfMergingEverythingConnectedByADoor() {
        var left = pixels(RoomMapGeometry.of(Set.of(new Cell(0, 0)), 14));
        var right = pixels(RoomMapGeometry.of(Set.of(new Cell(1, 0)), 14));
        assertFalse(left.contains(new Cell(13, 7))); assertFalse(right.contains(new Cell(14, 7)));
    }
}
