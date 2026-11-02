package cn.saodg.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SaodgThemeTest {
    /** Inspect the lookup configuration without calling ModList or starting Forge. */
    @Test void releasePackIdIsCheckedBeforeTheLegacyId() throws ReflectiveOperationException {
        var field = SaodgTheme.class.getDeclaredField("PACK_MODS");
        field.setAccessible(true);
        assertArrayEquals(new String[] {"sao_interface_packui", "sao"}, (String[]) field.get(null));
    }

    /** The first look must run: with checkedAt at Long.MIN_VALUE, now - checkedAt overflows and once skipped every look. */
    @Test void firstLookRunsThenOncePerSecond() {
        long now = System.currentTimeMillis();
        assertTrue(SaodgTheme.due(Long.MIN_VALUE, now));
        assertTrue(SaodgTheme.due(Long.MIN_VALUE, 0));
        assertFalse(SaodgTheme.due(now, now + 999));
        assertTrue(SaodgTheme.due(now, now + 1000));
    }
}
