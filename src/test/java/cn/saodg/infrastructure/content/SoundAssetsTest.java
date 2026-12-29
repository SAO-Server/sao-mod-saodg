package cn.saodg.infrastructure.content;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class SoundAssetsTest {
    @Test void everyRegisteredCueHasLocalizedSubtitleAndMonoVorbisAsset() throws Exception {
        var root = Path.of("src/main/resources/assets/saodg");
        var sounds = JsonParser.parseString(Files.readString(root.resolve("sounds.json"))).getAsJsonObject();
        var language = JsonParser.parseString(Files.readString(root.resolve("lang/zh_cn.json"))).getAsJsonObject();
        var source = Files.readString(Path.of("src/main/java/cn/saodg/platform/forge/DungeonSounds.java"));
        var cues = Pattern.compile("[A-Z_]+\\(\"([a-z_]+)\", \\.[0-9]+F(?:, [0-9]+)?\\)").matcher(source);
        int count = 0;
        while (cues.find()) {
            String id = cues.group(1); count++;
            assertTrue(sounds.has(id), id);
            var entry = sounds.getAsJsonObject(id);
            assertFalse(language.get(entry.get("subtitle").getAsString()).getAsString().isBlank(), id);
            assertEquals(1, entry.getAsJsonArray("sounds").size(), id);
            var sound = entry.getAsJsonArray("sounds").get(0);
            var name = sound.isJsonObject() ? sound.getAsJsonObject().get("name").getAsString() : sound.getAsString();
            if (id.equals("rune_portal_open")) {
                assertEquals(48, sound.getAsJsonObject().get("attenuation_distance").getAsInt(), "Wind reaches across the rune hall");
            }
            assertEquals("saodg:events/" + id, name);
            var data = Files.readAllBytes(root.resolve("sounds/events/" + id + ".ogg"));
            assertEquals("OggS", new String(data, 0, 4, StandardCharsets.US_ASCII), id);
            int identification = -1;
            for (int i = 0; i < data.length - 16; i++) {
                if (data[i] == 1 && new String(data, i + 1, 6, StandardCharsets.US_ASCII).equals("vorbis")) { identification = i; break; }
            }
            assertTrue(identification >= 0, "Missing Vorbis identification: " + id);
            assertEquals(1, data[identification + 11], "Positional audio must be mono: " + id);
        }
        assertTrue(count >= 14, "The cue scan must discover the event catalog");
        assertEquals(count, sounds.keySet().stream().filter(id -> !id.startsWith("combat_")).count(), "No orphan sound definitions");
        try (var files = Files.list(root.resolve("sounds/events"))) {
            assertEquals(count, files.filter(path -> path.toString().endsWith(".ogg")).count(), "No orphan sound assets");
        }
    }

    /** Combat cues are sent by name, so nothing but this test notices a misspelled or missing one. */
    @Test void everyCombatCueSentByNameHasSubtitlesAndMonoRecordings() throws Exception {
        var root = Path.of("src/main/resources/assets/saodg");
        var sounds = JsonParser.parseString(Files.readString(root.resolve("sounds.json"))).getAsJsonObject();
        var sent = new java.util.TreeSet<String>();
        try (var files = Files.walk(Path.of("src/main/java/cn/saodg/application"))) {
            for (var file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                for (var line : Files.readString(file).split("CombatEffects\\.sound\\(")) {
                    var cue = Pattern.compile("^[^\"\\n]*\"([a-z_]+)\"").matcher(line); if (cue.find() && !line.startsWith("import")) { sent.add("combat_" + cue.group(1)); }
                }
            }
        }
        assertTrue(sent.size() >= 10, "The cue scan must discover the combat sounds, was " + sent);
        // Confirmed sword counters play at the local crossing, without a server sound packet.
        var counter = Files.readString(Path.of("src/main/java/cn/saodg/client/combat/CounterReach.java"));
        var local = Pattern.compile("SoundEvent ([A-Z_]+) = cue\\(\"([a-z_]+)\"\\)").matcher(counter);
        int counters = 0;
        while (local.find()) {
            assertTrue(counter.contains("Cues." + local.group(1)), "Unused counter recording " + local.group(2));
            assertTrue(sent.add("combat_" + local.group(2)), "Duplicate counter recording " + local.group(2));
            counters++;
        }
        assertEquals(2, counters, "Both sword counter sounds must be covered");
        assertEquals(sent, new java.util.TreeSet<>(sounds.keySet().stream().filter(id -> id.startsWith("combat_")).toList()), "Every sent cue is defined and every definition is used");
        int recordings = 0;
        var names = new java.util.HashSet<String>();
        for (var id : sent) {
            var entry = sounds.getAsJsonObject(id);
            for (var locale : new String[] {"zh_cn", "en_us"}) {
                var language = JsonParser.parseString(Files.readString(root.resolve("lang/" + locale + ".json"))).getAsJsonObject();
                assertFalse(language.get(entry.get("subtitle").getAsString()).getAsString().isBlank(), id + " " + locale);
            }
            var variants = entry.getAsJsonArray("sounds");
            assertFalse(variants.isEmpty(), id);
            for (var recording : variants) {
                var name = recording.isJsonObject() ? recording.getAsJsonObject().get("name").getAsString() : recording.getAsString();
                assertTrue(name.startsWith("saodg:combat/"), name);
                assertTrue(names.add(name), "Duplicate combat recording " + name);
                var data = Files.readAllBytes(root.resolve(name.replace("saodg:", "sounds/") + ".ogg")); recordings++;
                int identification = new String(data, 0, 64, StandardCharsets.ISO_8859_1).indexOf("\u0001vorbis");
                assertTrue(identification >= 0, "Missing Vorbis identification: " + recording);
                assertEquals(1, data[identification + 11], "Positional audio must be mono: " + recording);
            }
        }
        try (var files = Files.list(root.resolve("sounds/combat"))) { assertEquals(recordings, files.count(), "No orphan combat recordings"); }
    }
}
