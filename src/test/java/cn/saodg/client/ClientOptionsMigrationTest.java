package cn.saodg.client;

import com.electronwill.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientOptionsMigrationTest {
    @Test void missingThemeMigratesAnExistingClientConfigWithoutResettingPreferences() {
        var config = CommentedConfig.inMemory();
        config.set("display.showHud", false); config.set("display.hudScale", .91);
        assertDoesNotThrow(() -> ClientOptions.SPEC.correct(config));
        assertEquals("follow_pack", config.get("display.theme"));
        assertFalse(config.<Boolean>get("display.showHud"));
        assertEquals(.91, ((Double) config.get("display.hudScale")).doubleValue());
        assertEquals(1.0, ((Double) config.get("display.mapScale")).doubleValue());
        assertTrue(ClientOptions.SPEC.isCorrect(config));
    }

    @Test void invalidThemeUsesTheCompatibleDefault() {
        var config = CommentedConfig.inMemory();
        config.set("display.theme", "unknown");
        assertDoesNotThrow(() -> ClientOptions.SPEC.correct(config));
        assertEquals("follow_pack", config.get("display.theme"));
        config.set("display.theme", 7);
        assertDoesNotThrow(() -> ClientOptions.SPEC.correct(config));
        assertEquals("follow_pack", config.get("display.theme"));
    }

    @Test void allSupportedModesRemainValidAfterMigration() {
        var config = CommentedConfig.inMemory();
        ClientOptions.SPEC.correct(config);
        for (String theme : new String[] {"follow_pack", "light", "dark", "auto"}) {
            config.set("display.theme", theme);
            assertTrue(ClientOptions.SPEC.isCorrect(config), theme);
            assertEquals(theme, config.get("display.theme"));
        }
    }
}
