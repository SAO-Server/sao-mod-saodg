package cn.saodg.domain.layout;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SimpleCombatRetirementTest {
    @Test void subterraneanV23PoolReplacesActiveRoomsAndArchivesLegacy48() throws Exception {
        Path data = Path.of("src/main/resources/data/saodg");
        var dungeon = JsonParser.parseString(Files.readString(data.resolve("dungeons/ruins_01.json"))).getAsJsonObject();
        assertEquals("subterranean-v23-20261225", dungeon.get("content_version").getAsString());
        assertEquals(32, dungeon.getAsJsonObject("layout").get("cell_size").getAsInt());
        Set<String> pool = new HashSet<>();
        dungeon.getAsJsonObject("layout").getAsJsonArray("room_pool").forEach(value -> pool.add(value.getAsString()));
        assertEquals(100, dungeon.getAsJsonObject("layout").getAsJsonArray("room_pool").size());
        assertEquals(100, pool.size());
        assertTrue(pool.stream().allMatch(id -> id.startsWith("saodg:subterranean/")), "All active rooms must come from saodg:subterranean/*");

        Map<String, Integer> kinds = new HashMap<>();
        boolean hasGuarded = false;
        for (String id : pool) {
            var room = JsonParser.parseString(Files.readString(data.resolve("rooms/" + id.substring(6) + ".json"))).getAsJsonObject();
            String type = room.get("type").getAsString();
            kinds.merge(type, 1, Integer::sum);
            if (type.equals("safe")) {
                assertEquals(0, room.get("enemies").getAsInt(), id);
                assertEquals(0, room.getAsJsonArray("spawns").size(), id);
                assertFalse(room.has("encounter"), "Safe room must not inherit a combat encounter: " + id);
                assertTrue(room.getAsJsonArray("ports").size() >= 2, "Safe room needs at least two ports: " + id);
            }
            if (type.equals("combat") && room.has("encounter")
                    && room.get("encounter").getAsString().equals("saodg:ruins/combat_guarded")) {
                hasGuarded = true;
            }
        }
        assertEquals(Map.of("boss", 4, "combat", 57, "elite", 11, "entrance", 5, "outpost", 6, "puzzle", 10, "safe", 7), kinds);
        assertTrue(hasGuarded, "At least one combat room must retain saodg:ruins/combat_guarded");
        assertFalse(Files.exists(data.resolve("rooms/finalized")), "Legacy finalized rooms must be retired");
        assertFalse(Files.exists(data.resolve("rooms/boss")), "Legacy boss rooms must be retired");
        assertFalse(Files.exists(data.resolve("rooms/special")), "Legacy special rooms must be retired");
    }
}
