package cn.saodg.domain.layout;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SimpleCombatRetirementTest {
    @Test void retiredPrototypesAreAbsentAndOtherRoomFamiliesRemain() throws Exception {
        Path data = Path.of("src/main/resources/data/saodg");
        var manifest = JsonParser.parseString(Files.readString(Path.of("docs/validation/authoring/SIMPLE_COMBAT_RETIREMENT_2026-10-30.json"))).getAsJsonObject();
        var dungeon = JsonParser.parseString(Files.readString(data.resolve("dungeons/ruins_01.json"))).getAsJsonObject();
        Set<String> pool = new HashSet<>(); dungeon.getAsJsonObject("layout").getAsJsonArray("room_pool").forEach(value -> pool.add(value.getAsString()));
        assertEquals(dungeon.getAsJsonObject("layout").getAsJsonArray("room_pool").size(), pool.size());
        for (var value : manifest.getAsJsonArray("retired_room_ids")) {
            String id = value.getAsString(); assertFalse(pool.contains(id));
            assertFalse(Files.exists(data.resolve("rooms/" + id.substring(6) + ".json")), id);
        }
        for (var value : manifest.getAsJsonArray("retired_template_ids")) {
            assertFalse(Files.exists(data.resolve("structures/" + value.getAsString().substring(6) + ".nbt")), value.getAsString());
        }
        for (String family : List.of("refined", "latest", "selected")) {
            assertFalse(Files.exists(data.resolve("rooms/" + family)), "Retired room family must be removed: " + family);
            assertFalse(Files.exists(data.resolve("structures/" + family)), "Retired template family must be removed: " + family);
        }
        assertFalse(Files.exists(data.resolve("rooms/fixed/torii_shrine.json")), "Retired safe room definition must be removed");
        assertFalse(Files.exists(data.resolve("structures/fixed/torii_shrine")), "Retired safe room templates must be removed");
        for (String legacyFunctional : List.of("boss_01", "outpost_01", "safe_01", "safe_02", "safe_gallery")) {
            assertFalse(pool.contains("saodg:ruins/" + legacyFunctional));
            assertFalse(Files.exists(data.resolve("rooms/ruins/" + legacyFunctional + ".json")), legacyFunctional);
        }
        assertFalse(Files.exists(data.resolve("structures/ruins")), "Retired ruins prototype templates must be removed");
        assertTrue(pool.containsAll(Set.of("saodg:ruins/entrance_01", "saodg:finalized/r036", "saodg:fixed/rune_blood_hall")));
        Map<String, Integer> kinds = new HashMap<>();
        for (String id : pool) {
            var room = JsonParser.parseString(Files.readString(data.resolve("rooms/" + id.substring(6) + ".json"))).getAsJsonObject();
            kinds.merge(room.get("type").getAsString(), 1, Integer::sum);
        }
        var imported = JsonParser.parseString(Files.readString(Path.of("docs/validation/authoring/FINALIZED_ROOM_IMPORT_2026-11-15.json"))).getAsJsonObject();
        assertEquals(imported.getAsJsonObject("counts").get("combat").getAsInt(), kinds.get("combat"));
        assertEquals(1, kinds.get("safe")); assertEquals(4, kinds.get("elite")); assertEquals(7, kinds.get("puzzle")); assertEquals(3, kinds.get("boss"));
        Set<String> finalized = new HashSet<>();
        imported.getAsJsonArray("rooms").forEach(value -> finalized.add(value.getAsJsonObject().get("id").getAsString()));
        for (String id : pool) {
            var room = JsonParser.parseString(Files.readString(data.resolve("rooms/" + id.substring(6) + ".json"))).getAsJsonObject();
            if (Set.of("combat", "safe").contains(room.get("type").getAsString())) { assertTrue(finalized.contains(id), "Only checked finalized rooms fill these roles"); }
            if (room.get("type").getAsString().equals("safe")) {
                assertEquals("saodg:finalized/r036", id);
                assertEquals(0, room.get("enemies").getAsInt()); assertEquals(0, room.getAsJsonArray("spawns").size());
                assertFalse(room.has("encounter"), "The rest area must not inherit a combat encounter");
                assertEquals(2, room.getAsJsonArray("ports").size(), "The main route needs both entry and exit");
            }
        }
        assertTrue(pool.containsAll(finalized));
        assertTrue(pool.stream().anyMatch(id -> {
            try {
                var room = JsonParser.parseString(Files.readString(data.resolve("rooms/" + id.substring(6) + ".json"))).getAsJsonObject();
                return room.has("encounter") && room.get("encounter").getAsString().equals("saodg:ruins/combat_guarded");
            } catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        }), "Replacing ordinary geometry must retain the guarded/miniboss encounter role");
        for (var value : imported.getAsJsonArray("retired_from_pool")) {
            String id = value.getAsString(); assertFalse(pool.contains(id));
            assertFalse(Files.exists(data.resolve("rooms/" + id.substring(6) + ".json")), "Retired room definition must be removed: " + id);
        }
        assertTrue(pool.containsAll(Set.of("saodg:ruins/puzzle_01", "saodg:ruins/puzzle_02", "saodg:ruins/puzzle_03",
                "saodg:special/balance", "saodg:special/flow", "saodg:special/circuit")), "Keep the original puzzles and all three new state puzzles");
        assertTrue(pool.contains("saodg:special/math_challenge"), "Add the math room without retiring any existing puzzle");
    }
}
