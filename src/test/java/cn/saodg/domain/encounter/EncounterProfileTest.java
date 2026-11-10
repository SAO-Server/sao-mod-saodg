package cn.saodg.domain.encounter;

import cn.saodg.infrastructure.content.EncounterProfiles;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EncounterProfileTest {
    private Map<String, EncounterProfile> presets() throws Exception {
        var json = JsonParser.parseString(Files.readString(Path.of("src/main/resources/saodg/encounters.json"))).getAsJsonObject();
        Map<String, EncounterProfile> result = new HashMap<>();
        json.getAsJsonObject("difficulties").entrySet().forEach(e -> result.put(e.getKey(), EncounterProfiles.parse(e.getValue().toString())));
        return result;
    }
    @Test void shippedPresetsIncreaseThreatAndRetainBoundedPopulation() throws Exception {
        var presets = presets(); double density = 0, health = 0;
        for (String id : List.of("trial", "standard", "elite", "extreme")) {
            var profile = presets.get(id);
            assertTrue(profile.density() > density); density = profile.density();
            double next = profile.stats("boss", 0, "").health(); assertTrue(next > health); health = next;
            assertEquals(profile, EncounterProfiles.parse(EncounterProfiles.encode(profile)));
            var tuning = new EncounterTuning("AUTO", 0, 1, 1, true, profile);
            for (int waves = 1; waves <= 64; waves++) {
                int count = tuning.population(5, 1, 3, waves);
                assertTrue(count >= 3 && count <= EncounterBalance.WAVE_CAP);
                assertTrue((count - 3) * waves <= EncounterBalance.OPTIONAL_BUDGET);
            }
        }
        assertTrue(presets.get("extreme").roster().stream().anyMatch(e -> e.entity().equals("cataclysm:draugr")));
        for (var profile : presets.values()) {
            for (int seed = 0; seed < 100; seed++) {
                assertTrue(NativeEncounterIds.ORDINARY.contains(profile.select(new Random(seed), true, true, false)));
                assertTrue(NativeEncounterIds.MINIBOSSES.contains(profile.select(new Random(seed), true, true, true)));
                assertFalse(NativeEncounterIds.approved(profile.select(new Random(seed), true, false, false)));
            }
        }
    }
    @Test void overridesAndWeightedDrawAreFrozenAndReproducible() throws Exception {
        var profile = presets().get("extreme");
        assertTrue(profile.stats("ordinary", 0, "saodg:end_golem").health() > profile.stats("ordinary", 0, "saodg:ruins_enemy").health());
        assertEquals(profile.roles().get("miniboss"), profile.stats("miniboss", 0, "saodg:end_golem"));
        var a = new Random(44); var b = new Random(44);
        for (int i = 0; i < 200; i++) {
            assertEquals(profile.select(a, true), profile.select(b, true));
            assertFalse(RoomEnemyRoster.SUPPORT.contains(profile.select(new Random(i), false)));
        }
        assertThrows(UnsupportedOperationException.class, () -> profile.roles().clear());
        var override = new EncounterProfile.Stats(999, 12, 10, .2, 1);
        var altered = new EncounterProfile(1, .02, .01, profile.roles(), profile.entities(), Map.of(3, override), profile.roster());
        assertEquals(override, altered.stats("boss", 2, "saodg:end_golem"));
    }
    @Test void expandedNativeRosterIsReachableAndKeepsEveryRoleSeparate() throws Exception {
        for (var profile : presets().values()) {
            assertEquals(profile.roster().size(), profile.roster().stream().map(EncounterProfile.Entry::entity).distinct().count());
            for (boolean miniboss : new boolean[] {false, true}) {
                Set<String> seen = new HashSet<>();
                var expected = new HashSet<>(miniboss ? NativeEncounterIds.MINIBOSSES : NativeEncounterIds.ORDINARY);
                var random = new Random(42);
                for (int i = 0; i < 10000; i++) {
                    String selected = profile.select(random, true, true, miniboss);
                    assertTrue(expected.contains(selected)); seen.add(selected);
                }
                assertEquals(expected, seen, "Every admitted native type has a nonzero default weight");
            }
        }
        assertTrue(presets().get("trial").roster().stream().filter(e -> e.entity().equals("mod_1cab0b39:goblin")).findFirst().orElseThrow().weight()
                > presets().get("extreme").roster().stream().filter(e -> e.entity().equals("mod_1cab0b39:goblin")).findFirst().orElseThrow().weight());
        var heavy = new EncounterProfile.Entry("mod_1cab0b39:empowered_enderbruiser", 1);
        var onlyHeavy = new EncounterProfile(1, 0, 0, Map.of(), Map.of(), Map.of(), List.of(heavy));
        assertEquals("", onlyHeavy.select(new Random(1), true, true, false));
        assertEquals(heavy.entity(), onlyHeavy.select(new Random(1), true, true, true));
        assertEquals("", onlyHeavy.select(new Random(1), true, false, true));
    }
    @Test void nativePreferenceWorksWithOldConstructOnlyFilesAndExcludesFinalBoss() throws Exception {
        var profile = presets().get("standard");
        var old = new EncounterProfile(profile.density(), profile.healthPerRoom(), profile.attackPerRoom(),
                profile.roles(), profile.entities(), profile.floors(), List.of(new EncounterProfile.Entry("saodg:ruins_enemy", 10)));
        assertEquals("", old.select(new Random(1), true, true, false), "Empty native draw invokes the existing audited native pool");
        assertEquals("", old.select(new Random(1), true, true, true));
        assertEquals("saodg:ruins_enemy", old.select(new Random(1), true, false, false));
        assertThrows(IllegalArgumentException.class, () -> new EncounterProfile.Entry(NativeEncounterIds.FINAL_BOSS, 1));
    }
    @Test void malformedOrUnsafeJsonCannotBeAccepted() throws Exception {
        String json = EncounterProfiles.encode(presets().get("trial"));
        assertThrows(RuntimeException.class, () -> EncounterProfiles.parse(json.replace("\"density\"", "\"densitty\"")));
        assertThrows(RuntimeException.class, () -> EncounterProfiles.parse(json.replace("mod_1cab0b39:goblin_guard", "minecraft:wither")));
        assertThrows(RuntimeException.class, () -> EncounterProfiles.parse(json.replace("\"speed\": 0.23", "\"speed\": 9")));
        assertThrows(IllegalArgumentException.class, () -> new EncounterProfile(Double.NaN, 0, 0, Map.of(), Map.of(), Map.of(), List.of()));
    }
}
