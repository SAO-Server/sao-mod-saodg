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
        assertEquals(count, sounds.size(), "No orphan sound definitions");
        try (var files = Files.list(root.resolve("sounds/events"))) {
            assertEquals(count, files.filter(path -> path.toString().endsWith(".ogg")).count(), "No orphan sound assets");
        }
    }
}
