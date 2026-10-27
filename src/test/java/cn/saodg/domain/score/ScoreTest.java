package cn.saodg.domain.score;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScoreTest {
    @Test
    void matchesDocumentedExamples() {
        assertEquals(300, score(10, 21600, 0).total());
        assertEquals("S+", score(10, 21600, 0).grade());
        assertEquals(275, score(5, 21600, 0).total());
        assertEquals(260, score(10, 28800, 0).total());
        assertEquals(288, score(10, 21600, 3).total());
    }
    @Test
    void thresholdsAndEmptyOptionalsAreExplicit() {
        assertEquals(300, Score.calculate(0, 0, true, 0, 0, 0, 0, 0, 20, 40, 0).total());
        assertEquals(220, Score.calculate(0, 0, true, 0, 0, 0, 0, 40, 20, 40, 0).total());
        assertEquals(0, Score.calculate(0, 1, false, 0, 1, 0, 1, Long.MAX_VALUE, 20, 40, Integer.MAX_VALUE).total());
        assertThrows(IllegalArgumentException.class, () -> Score.calculate(2, 1, false, 0, 0, 0, 0, 0, 20, 40, 0));
    }
    @Test
    void effectiveMechanismPresenceQualifiesWithoutDamage() {
        assertTrue(Score.eligible(6000, 36000, 1));
        assertTrue(Score.eligible(400, 1000, 1));
        assertFalse(Score.eligible(399, 1000, 1));
        assertFalse(Score.eligible(10000, 20000, 0));
    }
    private Score score(int secrets, long elapsed, int deaths) {
        return Score.calculate(10, 10, true, secrets, 10, 2, 2, elapsed, 21600, 36000, deaths);
    }
}
