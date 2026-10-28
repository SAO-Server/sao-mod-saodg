package cn.saodg.integration.ftb;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FtbReceiverBindingTest {
    @Test void staleCreatorCannotEvenParseConfigurationOrDiscoverOptionalFtbClasses() {
        var expired = new IllegalStateException("saodg.integration.stale_binding");
        var result = assertThrows(IllegalStateException.class,
                () -> FtbQuestReceiver.create(null, "not json", () -> { throw expired; }));
        assertSame(expired, result);
    }
    @Test void disabledConfigurationNeedsValidAuthorityButDoesNotLoadFtbOrWriteAFile() throws Exception {
        int[] checked = {0};
        assertNull(FtbQuestReceiver.create(null, "{\"schema_version\":1,\"enabled\":false}", () -> checked[0]++));
        assertEquals(1, checked[0]);
        assertThrows(NullPointerException.class, () -> FtbQuestReceiver.create(null, "{}", null));
    }
}
