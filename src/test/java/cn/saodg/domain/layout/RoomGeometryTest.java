package cn.saodg.domain.layout;

import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class RoomGeometryTest {
    @Test void internalSeamsExtendTemplateStatesWithoutCreatingDoorGeometry() {
        var square = new RoomShape(2, 2, Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(0, 1), new Cell(1, 1)));
        assertEquals(Set.of(new Point(1, 0, 0), new Point(0, 0, 1), new Point(1, 0, 1)), Set.copyOf(RoomGeometry.internalSeamOffsets(square, new Point(47, 30, 47))));
        assertTrue(RoomGeometry.internalSeamOffsets(square, new Point(95, 7, 23)).isEmpty());
        assertTrue(RoomGeometry.internalSeamOffsets(square, new Point(23, 7, 23)).isEmpty());
        var l = new RoomShape(2, 2, Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(0, 1)));
        for (int rotation = 0; rotation < 4; rotation++) {
            var shape = l.rotate(rotation);
            for (var cell : shape.cells()) {
                for (int dx : new int[]{0, 47}) { for (int dz : new int[]{0, 47}) {
                    var local = new Point(cell.x() * 48 + dx, 20, cell.z() * 48 + dz);
                    for (var gap : RoomGeometry.internalSeamOffsets(shape, local)) {
                        var physical = RoomGeometry.expand(local).add(gap);
                        assertTrue(shape.cells().contains(new Cell(physical.x() / 49, physical.z() / 49)), "Gap writes must remain inside saved cleanup regions");
                    }
                } }
            }
        }
    }
    @Test void detachedArenaFitsTheDocumentedSlotEnvelopeWithABufferFromExploration() {
        int stride = RoomGeometry.CELL_STRIDE;
        assertTrue(Layout.BOSS_ARENA_ORIGIN.x() * stride >= 6 * stride + stride);
        assertTrue((Layout.BOSS_ARENA_ORIGIN.x() + 1) * stride <= 512);
        assertTrue((Layout.BOSS_ARENA_ORIGIN.z() + 1) * stride <= 512);
    }
    @Test void opposedPortsMeetOnlyInTheInsertedBlockForAllRotations() {
        var shape = new RoomShape(2, 1, Set.of(new Cell(0, 0), new Cell(1, 0)));
        var port = new Port("east", new Point(95, 2, 21), new Point(95, 6, 26), Facing.EAST);
        var opposite = new Port("west", new Point(0, 2, 21), new Point(0, 6, 26), Facing.WEST);
        for (int turn = 0; turn < 4; turn++) {
            var rotated = port.rotate(shape, turn, 48);
            var physical = RoomGeometry.port(rotated);
            var centered = RoomGeometry.doorway(rotated, false);
            assertEquals(physical.min().add(new Point(rotated.facing().dx, 0, rotated.facing().dz)), centered.min());
            assertEquals(physical.max().add(new Point(rotated.facing().dx, 0, rotated.facing().dz)), centered.max());
            assertEquals(physical, RoomGeometry.doorway(rotated, true));
        }
        assertEquals(RoomGeometry.doorway(port, false).min(), RoomGeometry.doorway(opposite, false).min().add(new Point(98, 0, 0)));
        assertEquals(47, RoomGeometry.expand(47)); assertEquals(49, RoomGeometry.expand(48));
        assertEquals(96, RoomGeometry.expand(95)); assertEquals(98, RoomGeometry.expand(96));
    }
}
