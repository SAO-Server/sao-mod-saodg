package cn.saodg.application;

import cn.saodg.domain.progression.AdmissionRequirements.Route;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.domain.run.RunReview;
import cn.saodg.infrastructure.persistence.DungeonWorldData;
import cn.saodg.infrastructure.persistence.RunReviewCodec;
import cn.saodg.infrastructure.persistence.ShardedNbtStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HistoryCapacityTest {
    @Test void expandedSlotJournalRequiresCompleteTableAcrossRestart(@TempDir Path directory) throws Exception {
        var state = new CompoundTag(); state.putInt("schema_version", DungeonWorldData.SCHEMA); state.putLong("revision", 1);
        for (String key : new String[] {"runs", "returns", "rewards", "outbox"}) { state.put(key, new ListTag()); }
        var slots = new ListTag(); state.put("slots", slots);
        for (int i = 0; i < 66; i++) {
            var entry = new CompoundTag(); entry.putInt("slot", i); entry.putString("state", "QUARANTINED");
            entry.putUUID("run", UUID.randomUUID()); slots.add(entry);
            if (i == 3) { DungeonWorldData.validate(state); }
        }
        assertThrows(java.io.IOException.class, () -> DungeonWorldData.validate(state));
        state.putInt("slot_count", slots.size());
        var store = new ShardedNbtStore(directory.resolve("state.nbt")); store.save(state);
        var restored = store.load(); DungeonWorldData.validate(restored);
        assertEquals(slots, restored.get("slots"));
        slots.remove(4);
        assertThrows(java.io.IOException.class, () -> DungeonWorldData.validate(state));
        state.putInt("slot_count", slots.size());
        assertThrows(java.io.IOException.class, () -> DungeonWorldData.validate(state));
    }

    @Test void completionAndReviewHistoryBeyondTenThousandReopensAndAcceptsNewRecords(@TempDir Path directory) throws Exception {
        var state = new CompoundTag(); state.putInt("schema_version", DungeonWorldData.SCHEMA); state.putLong("revision", 1);
        for (String key : new String[] {"runs", "returns", "rewards", "slots", "outbox"}) { state.put(key, new ListTag()); }
        UUID player = new UUID(1, 1); var results = new ListTag(); var reviews = new ListTag();
        for (int i = 0; i < 10001; i++) {
            var result = new CompoundTag(); result.putUUID("id", new UUID(2, i)); result.putInt("score", 1);
            result.putString("result_type", "prototype_completed"); result.putString("reward_status", "NOT_IMPLEMENTED"); results.add(result);
            reviews.add(RunReviewCodec.encode(review(i, player)));
        }
        state.put("prototype_results", results); state.put("run_reviews", reviews);
        var path = directory.resolve("state.nbt"); new ShardedNbtStore(path).save(state);
        var restored = new ShardedNbtStore(path).load(); DungeonWorldData.validate(restored);
        var ledger = new RunReviewLedger(restored); assertEquals(10001, ledger.reserved());
        ledger.stage(review(10001, player)); ledger.checkpointConfirmed(); assertEquals(10002, ledger.reserved());
        var progression = new ProgressionService(restored, () -> true);
        var route = new Route("saodg:ruins_01", "trial");
        for (int i = 0; i < 10001; i++) { progression.index(new ProgressionService.Completion(new UUID(4, i), route, Set.of(player))); }
        progression.index(new ProgressionService.Completion(new UUID(4, 10001), route, Set.of(player)));
        assertEquals(10002, progression.clears(player, route));
    }
    private static RunReview review(int i, UUID player) {
        return new RunReview(new UUID(3, i), "saodg:ruins_01", "trial", RunReview.Outcome.FAILED,
                RunPhase.EXPLORING, "test", 10, 0, i, RunReview.Progress.unknown(), 2,
                Map.of(player, new RunReview.Member(1, 1)));
    }
}
