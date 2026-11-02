package cn.saodg.domain.reward;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RewardTuningTest {
    private final RewardProfile profile = new RewardProfile("tuning-test", List.of(new RewardProfile.Drop("saodg:trial_token", 1, 2, "")), List.of(new RewardProfile.Chest("common", 0, 0, List.of())));
    @Test void configuredXpPreservesItemRollAndWalletAndOldDefaults() {
        for (String difficulty : List.of("trial", "standard", "elite", "extreme")) {
            var old = profile.base(difficulty, 200, new Random(8), null, 1, 2);
            assertEquals(old, profile.base(difficulty, 200, new Random(8), null, 1, 2, RewardTuning.DEFAULT));
            var tuning = new RewardTuning(600, 1200, 2400, 17, 9);
            var changed = profile.base(difficulty, 200, new Random(8), null, 1, 2, tuning);
            assertEquals((long) tuning.maximum(difficulty) * 500 / 600 + 35, changed.dungeonXp());
            assertEquals(old.items(), changed.items()); assertEquals(0, changed.kolDelta());
        }
    }
    @Test void zeroAndMaximumAreBoundedAndFingerprintBindsEveryRewardField() {
        assertEquals(0, profile.base("trial", 300, new Random(1), null, 36, 72, new RewardTuning(0, 0, 0, 0, 0)).dungeonXp());
        assertEquals(10900000, profile.base("elite", 300, new Random(1), null, 36, 72, new RewardTuning(100000, 100000, 100000, 100000, 100000)).dungeonXp());
        assertThrows(IllegalArgumentException.class, () -> new RewardTuning(-1, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RewardTuning(0, 0, 0, 0, 100001));
        assertNotEquals(RewardTuning.DEFAULT.fingerprint(), new RewardTuning(120, 240, 420, 60, 30, 641).fingerprint());
        assertNotEquals(RewardTuning.DEFAULT.fingerprint(), new RewardTuning(120, 240, 420, 60, 31).fingerprint());
    }
}
