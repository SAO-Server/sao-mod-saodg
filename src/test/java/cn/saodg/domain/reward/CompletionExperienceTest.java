package cn.saodg.domain.reward;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class CompletionExperienceTest {
    @Test
    void bonusesAreBoundedMonotonicAndOrderedByDifficulty() {
        assertEquals(90, CompletionExperience.amount("trial", 0));
        assertEquals(180, CompletionExperience.amount("trial", 300));
        assertEquals(180, CompletionExperience.amount("standard", 0));
        assertEquals(360, CompletionExperience.amount("standard", 300));
        assertEquals(360, CompletionExperience.amount("elite", 0));
        assertEquals(720, CompletionExperience.amount("elite", 300));
        for (String difficulty : List.of("trial", "standard", "elite")) {
            for (int score = 1; score <= 300; score++) {
                assertTrue(CompletionExperience.amount(difficulty, score) >= CompletionExperience.amount(difficulty, score - 1));
            }
        }
        for (int score = 0; score <= 300; score++) {
            assertTrue(CompletionExperience.amount("trial", score) < CompletionExperience.amount("standard", score));
            assertTrue(CompletionExperience.amount("standard", score) < CompletionExperience.amount("elite", score));
        }
        assertThrows(IllegalArgumentException.class, () -> CompletionExperience.amount("trial", -1));
        assertThrows(IllegalArgumentException.class, () -> CompletionExperience.amount("elite", 301));
        assertThrows(IllegalArgumentException.class, () -> CompletionExperience.amount("unknown", 100));
    }

    @Test
    void dungeonXpRemainsInBaseRewardAndCannotBeBoughtThroughChestChoice() {
        var profile = new RewardProfile("xp-v2", List.of(), List.of(new RewardProfile.Chest("common", 0, 0, List.of()),
                new RewardProfile.Chest("treasured", 290, -1000, List.of())));
        assertEquals(60, profile.base("trial", 0, new Random(1)).dungeonXp());
        assertEquals(240, profile.base("standard", 300, new Random(1)).dungeonXp());
        assertEquals(420, profile.base("elite", 300, new Random(1)).dungeonXp());
        assertTrue(profile.chests(300, new Random(1)).values().stream().allMatch(chest -> chest.dungeonXp() == 0));
    }
}
