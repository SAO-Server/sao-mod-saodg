package cn.saodg.domain.reward;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RewardTest {
    private RewardPayload payload(String choice, int count) { return new RewardPayload("test-v1", choice, List.of(new RewardPayload.Item("saodg:trial_token", count, "")), 75, 0); }
    @Test
    void fixedSelectionAndReplayNeverCreateAnotherOperation() {
        var offer = new RewardOperation(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), RewardOperation.Kind.CHEST,
                Map.of("common", payload("common", 2), "fine", payload("fine", 4)), RewardOperation.State.OFFERED, "", 0);
        assertThrows(IllegalStateException.class, () -> offer.select("common", 1));
        var selected = offer.select("common", 0);
        assertSame(selected, selected.select("common", 0));
        assertThrows(IllegalStateException.class, () -> selected.select("fine", 1));
        var confirmed = selected.advance(RewardOperation.State.APPLIED_UNCONFIRMED).advance(RewardOperation.State.CONFIRMED);
        assertEquals(offer.id(), confirmed.id()); assertEquals(offer.runId(), confirmed.runId());
        assertEquals(payload("common", 2).hash(), confirmed.payload().hash());
        assertThrows(IllegalStateException.class, () -> confirmed.advance(RewardOperation.State.INTENT));
    }
    @Test
    void hashesBindEveryAssetFieldAndUseUnambiguousFraming() {
        var original = payload("common", 2); assertEquals(original.hash(), payload("common", 2).hash());
        assertNotEquals(original.hash(), payload("common", 3).hash());
        assertNotEquals(original.hash(), payload("fine", 2).hash());
        assertNotEquals(original.hash(), new RewardPayload("test-v2", "common", original.items(), 75, 0).hash());
        assertNotEquals(original.hash(), new RewardPayload("test-v1", "common", original.items(), 76, 0).hash());
        assertNotEquals(original.hash(), new RewardPayload("test-v1", "common", original.items(), 75, -1).hash());
        assertNotEquals(original.hash(), new RewardPayload("test-v1", "common", List.of(new RewardPayload.Item("saodg:trial_token", 2, "{test:1}")), 75, 0).hash());
    }
    @Test
    void independentRollsAreExpandedAndImmutableWithFreeChoiceAtEveryScore() {
        var profile = new RewardProfile("test-v1", List.of(new RewardProfile.Drop("saodg:trial_token", 1, 1, "")), List.of(
                new RewardProfile.Chest("common", 0, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 1, 4, ""))),
                new RewardProfile.Chest("rare", 290, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 5, 8, "")))));
        for (int score = 0; score <= 300; score++) {
            var rolled = profile.chests(score, new Random(score));
            assertTrue(rolled.containsKey("common")); assertEquals(score >= 290, rolled.containsKey("rare"));
            assertThrows(UnsupportedOperationException.class, () -> rolled.clear());
        }
        assertEquals(75, profile.base("trial", 300, new Random(1)).dungeonXp());
        assertEquals(150, profile.base("standard", 300, new Random(1)).dungeonXp());
        assertEquals(225, profile.base("elite", 300, new Random(1)).dungeonXp());
    }
}
