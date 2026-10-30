package cn.saodg.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static cn.saodg.client.DungeonMenuContext.Tab.*;
import static org.junit.jupiter.api.Assertions.*;

class DungeonMenuContextTest {
    @Test void entryAndReturnFollowActivityWithoutTakingOverRewardsOrReports() {
        UUID empty = new UUID(0, 0), id = UUID.randomUUID();
        var root = new CompoundTag(); root.put("run", run(id, "GENERATING"));
        assertEquals(ROOM, DungeonMenuContext.followActivity(LOBBY, empty, root));
        root.getCompound("run").putBoolean("read_only", true);
        assertEquals(MAP, DungeonMenuContext.followActivity(LOBBY, empty, root));
        assertEquals(MAP, DungeonMenuContext.followActivity(MAP, id, root));
        root.remove("run");
        assertEquals(GUIDE, DungeonMenuContext.followActivity(ROOM, id, root));
        assertEquals(GUIDE, DungeonMenuContext.followActivity(MAP, id, root));
        root.put("lobby", new CompoundTag());
        assertEquals(LOBBY, DungeonMenuContext.followActivity(ROOM, id, root));
        for (var tab : new cn.saodg.client.DungeonMenuContext.Tab[]{REWARDS, RESULTS, GUIDE}) {
            assertEquals(tab, DungeonMenuContext.followActivity(tab, id, root));
        }
    }

    @Test void menuFollowsThePlayersCurrentActivity() {
        var root = new CompoundTag(); assertEquals(GUIDE, DungeonMenuContext.initialTab(root));
        root.put("lobby", new CompoundTag()); assertEquals(LOBBY, DungeonMenuContext.initialTab(root));
        for (String phase : new String[]{"GENERATING", "EXPLORING", "BOSS_READY", "BOSS_ACTIVE", "RETURNING"}) {
            root.put("run", run(UUID.randomUUID(), phase)); assertEquals(ROOM, DungeonMenuContext.initialTab(root), phase);
        }
        root.getCompound("run").putBoolean("read_only", true); assertEquals(MAP, DungeonMenuContext.initialTab(root));
    }

    @Test void explicitCommandsAndInvitationsKeepTheirRequestedPage() {
        var root = new CompoundTag(); root.put("run", run(UUID.randomUUID(), "BOSS_ACTIVE"));
        root.putBoolean("open_rewards", true); assertEquals(REWARDS, DungeonMenuContext.initialTab(root));
        root.putBoolean("open_rewards", false); root.putBoolean("open_party", true); assertEquals(LOBBY, DungeonMenuContext.initialTab(root));
        root.putBoolean("open_party", false); root.put("invitation", new CompoundTag()); assertEquals(LOBBY, DungeonMenuContext.initialTab(root));
    }

    @Test void settlementDoesNotMistakeAnOlderRunsRewardForTheCurrentReward() {
        var id = UUID.randomUUID(); var older = UUID.randomUUID(); var root = new CompoundTag(); root.put("run", run(id, "SETTLING"));
        var results = new ListTag(); var result = new CompoundTag(); result.putUUID("id", id); results.add(result); root.put("results", results);
        var offers = new ListTag(); var oldOffer = new CompoundTag(); oldOffer.putUUID("run", older); offers.add(oldOffer); root.put("rewards", offers);
        assertEquals(-1, DungeonMenuContext.currentOfferIndex(root)); assertEquals(RESULTS, DungeonMenuContext.initialTab(root));
        var currentOffer = new CompoundTag(); currentOffer.putUUID("run", id); offers.add(currentOffer);
        assertEquals(1, DungeonMenuContext.currentOfferIndex(root)); assertEquals(REWARDS, DungeonMenuContext.initialTab(root));
    }

    @Test void physicalSettlementChestShowsItsOwnReportWithoutChangingExplicitRewardHistoryRequests() {
        var id = UUID.randomUUID(); var root = new CompoundTag(); root.put("run", run(id, "SETTLING")); root.putBoolean("open_rewards", true);
        var results = new ListTag(); var older = new CompoundTag(); older.putUUID("id", UUID.randomUUID()); results.add(older);
        var current = new CompoundTag(); current.putUUID("id", id); results.add(current); root.put("results", results);
        assertEquals(REWARDS, DungeonMenuContext.initialTab(root));
        root.putBoolean("focus_current_run", true); var before = root.copy();
        assertEquals(RESULTS, DungeonMenuContext.initialTab(root)); assertEquals(1, DungeonMenuContext.currentResultIndex(root));
        assertEquals(before, root);
    }

    private static CompoundTag run(UUID id, String phase) {
        var run = new CompoundTag(); run.putUUID("id", id); run.putString("phase", phase); return run;
    }
}
