package cn.saodg.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class LightBrushTest {
    private static final Path SHADERS = Path.of("src/main/resources/assets/saodg/shaders/core");

    @Test void plainShapesAreUnevenButNeverJump() {
        float low = 1, high = 0;
        for (double x = -6; x < 6; x += .05) {
            float here = LightBrush.rough(x, 2.3), next = LightBrush.rough(x + .05, 2.3);
            assertTrue(here >= 0 && here <= 1); assertTrue(Math.abs(here - next) < .12F, "Neighbouring vertices must not flicker against each other"); low = Math.min(low, here); high = Math.max(high, here);
        }
        assertTrue(high - low > .4F);
    }
    /** A number that differs between the two files would silently draw one thing with the surface of another. */
    @Test void surfacesHaveTheSameNumbersInJavaAndInTheShader() throws Exception {
        String source = Files.readString(SHADERS.resolve("combat_light.fsh")); int seen = 0;
        for (var field : LightBrush.class.getFields()) {
            if (field.getType() != int.class || field.getName().equals("BODIES")) { continue; }
            var found = Pattern.compile("\\b" + field.getName() + " = (\\d+)").matcher(source); assertTrue(found.find(), field.getName()); assertEquals(field.getInt(null), Integer.parseInt(found.group(1)), field.getName()); seen++;
        }
        assertEquals(14, seen);
        assertEquals(8, LightBrush.BODIES, "The shader takes two matrices of four bodies");
    }
    /** The game does not load a shader whose declared uniforms are missing, and players would fall back to the plain look. */
    @Test void everyUniformIsDeclaredWithTheSizeTheShaderUses() throws Exception {
        for (String name : new String[] {"combat_zone", "combat_light", "combat_glow"}) {
            String source = Files.readString(SHADERS.resolve(name + ".vsh")) + Files.readString(SHADERS.resolve(name + ".fsh")); var declared = JsonParser.parseString(Files.readString(SHADERS.resolve(name + ".json"))).getAsJsonObject().getAsJsonArray("uniforms");
            var used = Pattern.compile("uniform (int|float|vec2|vec3|vec4|mat4) (\\w+);").matcher(source); int count = 0;
            while (used.find()) {
                int size = switch (used.group(1)) { case "int", "float" -> 1; case "vec2" -> 2; case "vec3" -> 3; case "vec4" -> 4; default -> 16; }; boolean match = false;
                for (var entry : declared) { var uniform = entry.getAsJsonObject(); if (uniform.get("name").getAsString().equals(used.group(2))) { assertEquals(size, uniform.get("count").getAsInt(), name + "." + used.group(2)); match = true; } }
                assertTrue(match, name + "." + used.group(2)); count++;
            }
            assertTrue(count >= 3);
        }
    }
    @Test void theLightVersionStopsDecoratingAtItsLimit() {
        assertTrue(LightBrush.room(0, LightBrush.LIGHT_QUADS - 1)); assertFalse(LightBrush.room(0, LightBrush.LIGHT_QUADS));
        assertTrue(LightBrush.room(1, 50_000)); assertTrue(LightBrush.room(2, 50_000));
    }
}
