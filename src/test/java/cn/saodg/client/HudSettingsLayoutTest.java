package cn.saodg.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HudSettingsLayoutTest {
    @Test void saoRowsLeaveRoomForTheNoteAndFooterAtSmallResolutions() {
        for (int height : new int[]{240, 300, 360, 450, 540}) {
            var layout = new HudSettingsLayout(320, height);
            assertTrue(layout.saoVisibleRows() * 26 + 112 <= layout.panelHeight());
        }
        assertEquals(4, new HudSettingsLayout(320, 240).saoVisibleRows());
        assertEquals(7, new HudSettingsLayout(640, 400).saoVisibleRows());
    }
}
