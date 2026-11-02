package cn.saodg.infrastructure.content;

import cn.saodg.domain.encounter.EncounterProfile;
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.io.*;

/** Read once at admission; invalid files reject the new run before a slot is allocated. */
public final class EncounterProfiles {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static EncounterProfile parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        if (!object.keySet().equals(java.util.Set.of("density", "healthPerRoom", "attackPerRoom", "roles", "entities", "floors", "roster"))) {
            throw new IllegalArgumentException("unknown or missing encounter profile field");
        }
        for (String section : java.util.List.of("roles", "entities", "floors")) {
            for (var value : object.getAsJsonObject(section).entrySet()) {
                if (!value.getValue().getAsJsonObject().keySet().equals(java.util.Set.of("health", "attack", "armor", "speed", "knockbackResistance"))) {
                    throw new IllegalArgumentException("missing or unknown stats field in " + section + ":" + value.getKey());
                }
            }
        }
        for (var value : object.getAsJsonArray("roster")) {
            if (!value.getAsJsonObject().keySet().equals(java.util.Set.of("entity", "weight"))) { throw new IllegalArgumentException("invalid roster fields"); }
        }
        return GSON.fromJson(object, EncounterProfile.class);
    }
    public static String encode(EncounterProfile profile) { return GSON.toJson(profile); }
    public static EncounterProfile load(String difficulty) throws IOException {
        Path path = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("saodg/encounters.json");
        if (!Files.exists(path)) {
            Files.createDirectories(path.getParent());
            try (InputStream source = EncounterProfiles.class.getResourceAsStream("/saodg/encounters.json")) {
                if (source == null) { throw new IOException("missing bundled encounter profiles"); }
                try { Files.copy(source, path); } catch (FileAlreadyExistsException ignored) { }
            }
        }
        if (Files.size(path) > 262144) { throw new IOException("encounters.json exceeds 256 KiB"); }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!root.keySet().equals(java.util.Set.of("schema_version", "difficulties")) || root.get("schema_version").getAsInt() != 1
                    || !root.getAsJsonObject("difficulties").keySet().equals(java.util.Set.of("trial", "standard", "elite", "extreme"))) {
                throw new IllegalArgumentException("expected schema 1 and all four difficulties");
            }
            EncounterProfile selected = null;
            for (var entry : root.getAsJsonObject("difficulties").entrySet()) {
                var profile = parse(entry.getValue().toString());
                if (entry.getKey().equals(difficulty)) { selected = profile; }
            }
            if (selected == null) { throw new IllegalArgumentException("unknown difficulty"); }
            return selected;
        } catch (RuntimeException error) { throw new IOException("Invalid " + path + ": " + error.getMessage(), error); }
    }
    private EncounterProfiles() {}
}
