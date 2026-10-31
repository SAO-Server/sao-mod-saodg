package cn.saodg.domain.reward;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RewardTest {
    @Test void optionalMathBonusesStackWithCircuitWithoutChangingItemsOrWallet() {
        var profile = new RewardProfile("math", List.of(new RewardProfile.Drop("saodg:trial_token",1,4,"")), List.of(new RewardProfile.Chest("common",0,0,List.of())));
        for (int math=0;math<=2;math++) {
            var base = profile.base("trial",300,new Random(5),null,1);
            var bonus = profile.base("trial",300,new Random(5),null,1,math);
            assertEquals(base.dungeonXp()+math*30,bonus.dungeonXp()); assertEquals(base.items(),bonus.items()); assertEquals(0,bonus.kolDelta());
        }
        assertThrows(IllegalArgumentException.class,()->profile.base("trial",300,new Random(0),null,0,73));
    }
    @Test void optionalCircuitRewardAddsFixedXpWithoutRerollingItemsOrChargingKol() {
        var profile = new RewardProfile("test-v1", List.of(new RewardProfile.Drop("saodg:trial_token", 1, 4, "")),
                List.of(new RewardProfile.Chest("common", 0, 0, List.of())));
        for (String difficulty : List.of("trial", "standard", "elite")) {
            var base = profile.base(difficulty, 200, new Random(4), null);
            var bonus = profile.base(difficulty, 200, new Random(4), null, 1);
            assertEquals(base.dungeonXp() + 60, bonus.dungeonXp());
            assertEquals(base.items(), bonus.items()); assertEquals(0, bonus.kolDelta());
            assertEquals(base, profile.base(difficulty, 200, new Random(4), null, 0));
        }
        assertThrows(IllegalArgumentException.class, () -> profile.base("trial", 300, new Random(0), null, -1));
        assertThrows(IllegalArgumentException.class, () -> profile.base("trial", 300, new Random(0), null, 37));
    }
    @Test
    void legacyPayloadHashStaysStableAndBoundRecipientChangesItsIdentity() {
        assertEquals(RewardPayload.sha256("7:test-v16:common2:751:017:saodg:trial_token1:20:"), payload("common", 2).hash());
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var first = new RewardPayload("materials-test", "base", List.of(new RewardPayload.Item("saodg:ruins_fragment", 2, "", a)), 75, 0);
        var second = new RewardPayload("materials-test", "base", List.of(new RewardPayload.Item("saodg:ruins_fragment", 2, "", b)), 75, 0);
        assertTrue(first.hasBoundMaterials()); assertNotEquals(first.hash(), second.hash());
        assertNotEquals(first.hash(), new RewardPayload("materials-test", "base", List.of(new RewardPayload.Item("saodg:ruins_fragment", 2, "")), 75, 0).hash());
        assertThrows(IllegalArgumentException.class, () -> new RewardPayload.Item("minecraft:diamond_sword", 1, "", a));
    }
    @Test
    void conditionalMaterialDropsUseFixedRecipientAndDoNotLeakIntoTrial() {
        var core = new RewardProfile.Drop("saodg:seal_core", 1, 1, "", .25, true, Set.of("standard", "elite")); UUID player = UUID.randomUUID();
        var hit = new Random(1) { @Override public double nextDouble() { return .1; } };
        var miss = new Random(1) { @Override public double nextDouble() { return .5; } };
        assertTrue(core.roll(hit, "trial", player).isEmpty()); assertTrue(core.roll(miss, "standard", player).isEmpty());
        assertEquals(player, core.roll(hit, "standard", player).orElseThrow().boundTo());
        assertThrows(IllegalArgumentException.class, () -> core.roll(hit, "elite", null));
        assertThrows(IllegalArgumentException.class, () -> new RewardProfile.Drop("saodg:seal_core", 1, 1, "", Double.NaN, true, Set.of("elite")));
        assertThrows(IllegalArgumentException.class, () -> new RewardProfile.Drop("saodg:seal_core", 1, 1, "", 0, true, Set.of("elite")));
        var guaranteed = new RewardProfile.Drop("saodg:trial_token", 1, 1, "");
        assertTrue(guaranteed.roll(new Random(2) { @Override public double nextDouble() { throw new AssertionError("legacy guaranteed drops must not consume chance RNG"); } }, "trial", null).isPresent());
    }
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
        assertEquals(120, profile.base("trial", 300, new Random(1)).dungeonXp());
        assertEquals(240, profile.base("standard", 300, new Random(1)).dungeonXp());
        assertEquals(420, profile.base("elite", 300, new Random(1)).dungeonXp());
    }
}
