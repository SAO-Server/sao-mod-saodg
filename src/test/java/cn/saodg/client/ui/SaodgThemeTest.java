package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class SaodgThemeTest {
    /** Inspect the lookup configuration without calling ModList or starting Forge. */
    @Test void releasePackIdIsCheckedBeforeTheLegacyId() throws ReflectiveOperationException {
        var field = SaodgTheme.class.getDeclaredField("PACK_MODS");
        field.setAccessible(true);
        assertArrayEquals(new String[] {"sao_interface_packui", "sao"}, (String[]) field.get(null));
    }
}
