package cn.saodg.integration.sao;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;

class StoryFloorAccessTest {
    @Test void extendsGearAccessWithoutChangingLegacyClearance() {
        assertEquals(1, StoryFloorAccess.contract());
        assertEquals(6, StoryFloorAccess.unlocked(2, List.of(StoryFloorAccess.PREFIX + "6")));
        assertEquals(15, StoryFloorAccess.unlocked(15, List.of(StoryFloorAccess.PREFIX + "6")));
        assertEquals(3, StoryFloorAccess.unlocked(3, List.of("unrelated")));
    }

    @Test void invalidOrConflictingStoryProofCannotRaiseAccess() {
        org.junit.jupiter.api.Assertions.assertFalse(StoryFloorAccess.supportedOwner("unknown-upstream-build"));
        for (String suffix : List.of("", "0", "1", "12", "20", "06", "6.0", "-1", "2147483648")) {
            assertEquals(2, StoryFloorAccess.unlocked(2, List.of(StoryFloorAccess.PREFIX + suffix)));
        }
        assertEquals(2, StoryFloorAccess.unlocked(2, List.of(StoryFloorAccess.PREFIX + "6", StoryFloorAccess.PREFIX + "7")));
        assertEquals(11, StoryFloorAccess.unlocked(1, List.of(StoryFloorAccess.PREFIX + "11")));
    }
}
