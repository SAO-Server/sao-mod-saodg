package cn.saodg.client;

import com.google.gson.stream.JsonReader;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class UiLanguageContractTest {
    private static final Path LANG = Path.of("src/main/resources/assets/saodg/lang/zh_cn.json");
    @Test void mergedLanguageCannotSilentlyOverrideAnExistingTranslation() throws Exception {
        try (var reader = new JsonReader(Files.newBufferedReader(LANG))) {
            var keys = new HashSet<String>(); reader.beginObject();
            while (reader.hasNext()) { String key = reader.nextName(); assertTrue(keys.add(key), "Duplicate key: " + key); reader.nextString(); }
            reader.endObject(); assertTrue(keys.size() > 1100);
        }
    }
    @Test void eventStatusRetainsBothArgumentsAndTheShortcutHasItsOwnLabel() throws Exception {
        var lang = JsonParser.parseString(Files.readString(LANG)).getAsJsonObject();
        assertEquals(2, lang.get("saodg.ui.room_event").getAsString().split("%s", -1).length - 1);
        assertFalse(lang.get("saodg.ui.room_event_command").getAsString().contains("%"));
    }
}
