package cn.saodg.domain.progression;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DungeonLevelTest {
    @Test
    void boundariesUseTheDocumentedCumulativeThresholds() {
        assertEquals(1, DungeonLevel.of(0).level());
        assertEquals(1, DungeonLevel.of(99).level());
        assertEquals(2, DungeonLevel.of(100).level());
        assertEquals(2, DungeonLevel.of(399).level());
        assertEquals(3, DungeonLevel.of(400).level());
        assertEquals(19, DungeonLevel.of(36099).level());
        assertTrue(DungeonLevel.of(36100).capped());
        assertEquals(1, DungeonLevel.of(399).remaining());
        assertEquals(300, DungeonLevel.of(100).span());
    }
    @Test
    void largeBalancesRemainAtTheCapWithoutOverflowOrNegativeLevels() {
        var capped = DungeonLevel.of(Long.MAX_VALUE);
        assertEquals(20, capped.level()); assertEquals(Long.MAX_VALUE, capped.xp());
        assertEquals(0, capped.remaining()); assertEquals(0, capped.span());
        assertThrows(IllegalArgumentException.class, () -> DungeonLevel.of(-1));
        assertThrows(IllegalArgumentException.class, () -> new DungeonLevel(0, 20, 36100, 36100));
    }
}
