package cn.saodg.domain.config;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static cn.saodg.domain.config.ConfigValueRules.Kind.*;

class ConfigValueRulesTest {
    @Test void rejectsNonFiniteOutOfRangeAndAmbiguousScalars() {
        for (String text : List.of("NaN", "Infinity", "1e309", "-1", "9", " 2", "2 ")) {
            assertThrows(IllegalArgumentException.class, () -> ConfigValueRules.parse(DECIMAL, text, 0, 8, List.of()));
        }
        for (String text : List.of("1.5", "2147483648", "", "0x10")) {
            assertThrows(IllegalArgumentException.class, () -> ConfigValueRules.parse(INTEGER, text, 0, 8192, List.of()));
        }
        assertEquals(0, ConfigValueRules.parse(INTEGER, "0", 0, 8192, List.of()));
        assertEquals(8192, ConfigValueRules.parse(INTEGER, "8192", 0, 8192, List.of()));
        assertEquals(.5, ConfigValueRules.parse(DECIMAL, "0.5", .5, 6, List.of()));
    }
    @Test void acceptsOnlyDeclaredBooleanEnumAndDimensionRepresentations() {
        assertEquals(true, ConfigValueRules.parse(BOOLEAN, "true", 0, 0, List.of()));
        for (String text : List.of("1", "TRUE", "yes", "")) {
            assertThrows(IllegalArgumentException.class, () -> ConfigValueRules.parse(BOOLEAN, text, 0, 0, List.of()));
        }
        assertThrows(IllegalArgumentException.class, () -> ConfigValueRules.parse(ENUM, "OTHER", 0, 0, List.of("STANDALONE")));
        assertEquals("minecraft:overworld", ConfigValueRules.parse(DIMENSION, "minecraft:overworld", 0, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> ConfigValueRules.parse(DIMENSION, "Overworld", 0, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> ConfigValueRules.parse(DIMENSION, "x".repeat(65), 0, 0, List.of()));
    }
}
