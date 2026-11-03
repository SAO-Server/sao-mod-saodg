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
        for (String name : List.of("sword_oath", "seal_tomb", "folded_sword_viaduct", "crescent_drydock", "rootcourt_cloister", "silver_cathedral", "dry_aqueduct")) {
            assertTrue(pool.contains("saodg:refined/" + name));
        }
        for (String name : List.of("04_clock_keep", "05_seal_observatory", "19_fan_sword_school")) { assertTrue(pool.contains("saodg:latest/" + name)); }
        assertTrue(pool.containsAll(Set.of("saodg:ruins/entrance_01", "saodg:fixed/torii_shrine", "saodg:fixed/rune_blood_hall")));
        Map<String, Integer> kinds = new HashMap<>();
        for (String id : pool) {
            var room = JsonParser.parseString(Files.readString(data.resolve("rooms/" + id.substring(6) + ".json"))).getAsJsonObject();
            kinds.merge(room.get("type").getAsString(), 1, Integer::sum);
        }
        assertEquals(63, kinds.get("combat")); assertEquals(4, kinds.get("elite")); assertEquals(7, kinds.get("puzzle")); assertEquals(3, kinds.get("boss"));
        assertTrue(pool.containsAll(Set.of("saodg:ruins/puzzle_01", "saodg:ruins/puzzle_02", "saodg:ruins/puzzle_03",
                "saodg:special/balance", "saodg:special/flow", "saodg:special/circuit")), "Keep the original puzzles and all three new state puzzles");
        assertTrue(pool.contains("saodg:special/math_challenge"), "Add the math room without retiring any existing puzzle");
    }
}
