package cn.saodg.domain.layout;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class PortalAlignmentTest {
    private static final RoomShape SHAPE = new RoomShape(1, 1, Set.of(new Cell(0, 0)));
    private static final Port ENTRY = new Port("north", new Point(21, 2, 0), new Point(26, 6, 0), Facing.NORTH);
    private static final List<Point> MASK = List.of(new Point(19, 6, 38), new Point(28, 6, 38), new Point(23, 23, 38));
    @Test void oppositeEntryAndPortalKeepTheirCenterlineInEveryRotation() {
        for (int turn = 0; turn < 4; turn++) {
            int rotation = turn;
            assertDoesNotThrow(() -> PortalAlignment.validate(ENTRY.rotate(SHAPE, rotation, 48), Facing.SOUTH.rotate(rotation),
                    MASK.stream().map(point -> SHAPE.rotatePoint(point, rotation, 48)).toList()));
        }
    }
    @Test void facingShiftedAndBehindEntryMasksAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> PortalAlignment.validate(ENTRY, Facing.NORTH, MASK));
        assertThrows(IllegalArgumentException.class, () -> PortalAlignment.validate(ENTRY, Facing.SOUTH, MASK.stream().map(point -> point.add(new Point(1, 0, 0))).toList()));
        assertThrows(IllegalArgumentException.class, () -> PortalAlignment.validate(ENTRY, Facing.SOUTH, MASK.stream().map(point -> point.add(new Point(0, 0, -40))).toList()));
    }
}
