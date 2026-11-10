package cn.saodg.domain.reward;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class WeightedRewardTest {
    private RewardProfile.Drop drop(String id) { return new RewardProfile.Drop(id, 1, 1, ""); }
    @Test void ticketBoundariesSelectExactlyOneEntryPerRoll() {
        var chest = new RewardProfile.Chest("common", 0, 0, List.of(drop("saodg:trial_token")), 2,
                List.of(new RewardProfile.WeightedDrop(drop("minecraft:diamond"), 2),
                        new RewardProfile.WeightedDrop(drop("minecraft:emerald"), 3)));
        for (int ticket = 0; ticket < 5; ticket++) {
            final int selected = ticket;
            var random = new Random() {
                @Override public int nextInt(int bound) { return bound == 5 ? selected : 0; }
            };
            var items = chest.roll(random, "standard", null);
            assertEquals(3, items.size());
            assertEquals("saodg:trial_token", items.get(0).id());
            assertEquals(ticket < 2 ? "minecraft:diamond" : "minecraft:emerald", items.get(1).id());
            assertEquals(items.get(1), items.get(2));
        }
    }
    @Test void rejectsInvalidAndOversizedPools() {
        assertThrows(IllegalArgumentException.class, () -> new RewardProfile.WeightedDrop(drop("minecraft:diamond"), 0));
        assertThrows(IllegalArgumentException.class, () -> new RewardProfile.Chest("common", 0, 0, List.of(), 1, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RewardProfile.Chest("common", 0, 0, List.of(drop("minecraft:diamond")), 64,
                List.of(new RewardProfile.WeightedDrop(drop("minecraft:diamond"), 1))));
    }
}
