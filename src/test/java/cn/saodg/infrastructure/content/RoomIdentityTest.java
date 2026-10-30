package cn.saodg.infrastructure.content;

import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Facing;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.Port;
import cn.saodg.domain.layout.RoomShape;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RoomIdentityTest {
    private static final RoomShape SINGLE = new RoomShape(1, 1, Set.of(new Cell(0, 0)));
    private static final List<Port> PORTS = List.of(new Port("west", new Point(0, 2, 21), new Point(0, 6, 26), Facing.WEST));
    private static final String JSON = """
            {"identity":{"display_name":"room.saodg.selected.single.garden","catalog_ids":[49,50],
            "source":"batch/garden","shape":"single","theme":"garden","connections":"dead_end"}}
            """;

    @Test void legacyRoomsRemainReadableAndSelectedAliasesAreSearchable() {
        assertNull(RoomIdentity.parse(JsonParser.parseString("{}").getAsJsonObject(), SINGLE, PORTS));
        var identity = RoomIdentity.parse(JsonParser.parseString(JSON).getAsJsonObject(), SINGLE, PORTS);
        assertTrue(identity.matches("50")); assertTrue(identity.matches("050")); assertTrue(identity.matches("SINGLE")); assertTrue(identity.matches("garden"));
        assertFalse(identity.matches("5")); assertFalse(identity.matches("square"));
        assertThrows(UnsupportedOperationException.class, () -> identity.catalogIds().add(51));
    }

    @Test void labelsCannotContradictGeometryOrLoseSourceIdentity() {
        for (String bad : List.of(JSON.replace("single\",", "square\","), JSON.replace("dead_end", "straight"),
                JSON.replace("49,50", "49,49"), JSON.replace("49,50", "49,50.5"), JSON.replace("batch/garden", "../garden"),
                JSON.replace("\"garden\",\"connections\"", "\"unknown\",\"connections\""))) {
            assertThrows(RuntimeException.class, () -> RoomIdentity.parse(JsonParser.parseString(bad).getAsJsonObject(), SINGLE, PORTS));
        }
    }

    @Test void sparseShapesUseTheirActualCellsRatherThanTheirBoundingRectangle() {
        var tee = new RoomShape(3, 2, Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0), new Cell(1, 1)));
        for (int turn = 0; turn < 4; turn++) { assertEquals("t", RoomIdentity.shapeOf(tee.rotate(turn))); }
        assertThrows(IllegalArgumentException.class, () -> RoomIdentity.shapeOf(
                new RoomShape(3, 2, Set.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0), new Cell(0, 1)))));
    }
}
