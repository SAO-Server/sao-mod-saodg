package cn.saodg.application;

import cn.saodg.api.RewardTransactionPort;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.RewardCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersonalHistoryTest {
    private static final UUID FIRST = new UUID(1, 1);
    private static final UUID SECOND = new UUID(1, 2);
    private static final UUID NEWCOMER = new UUID(1, 3);

    @Test
    void completionIndexReadsOnlyTheRequestedMembersJournalTail() {
        var records = new ListTag();
        for (int i = 0; i < 8000; i++) {
            records.add(completion(i, i % 500 == 0 ? FIRST : SECOND));
        }
        var state = new CompoundTag();
        state.put("prototype_results", records);
        var history = new CompletionHistory(state);

        // Old records have no history sequence. The tail still follows journal order.
        var original = history.recent(FIRST, 10);
        assertEquals(List.of(7500L, 7000L, 6500L, 6000L, 5500L, 5000L, 4500L, 4000L, 3500L, 3000L),
                original.stream().map(entry -> entry.result().getUUID("id").getLeastSignificantBits()).toList());
        assertTrue(original.stream().allMatch(entry -> entry.member().getUUID("id").equals(FIRST)));
        assertEquals(7999, history.recent(SECOND, 1).get(0).result().getUUID("id").getLeastSignificantBits());
        assertTrue(history.recent(NEWCOMER, 10).isEmpty());

        var appended = completion(8000, FIRST);
        records.add(appended);
        assertFalse(history.contains(appended.getUUID("id")));
        assertEquals(original, history.recent(FIRST, 10));
        history.index(appended);
        history.index(appended);
        assertEquals(8000, history.recent(FIRST, 10).get(0).result().getUUID("id").getLeastSignificantBits());
        assertEquals(7500, history.recent(FIRST, 10).get(1).result().getUUID("id").getLeastSignificantBits());
        assertTrue(history.recent(FIRST, 0).isEmpty());
    }

    @Test
    void restoredRewardIndexKeepsCurrentRunFirstAndCapsOnlyPersonalPendingOffers(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var currentRun = new UUID(3, 28);
        var saved = new ListTag();
        for (int i = 0; i < 10000; i++) { saved.add(RewardCodec.operation(offer(i, new UUID(2, i), SECOND, false))); }
        var personal = new ArrayList<RewardOperation>();
        for (int i = 0; i < 30; i++) {
            var offer = offer(10000 + i, new UUID(3, i), FIRST, i % 5 == 0);
            personal.add(offer);
            saved.add(RewardCodec.operation(offer));
        }
        var state = new CompoundTag();
        state.put("rewards", saved);
        state.put("outbox", new ListTag());
        var journal = new cn.saodg.infrastructure.persistence.ShardedNbtStore(directory.resolve("state.nbt"));
        journal.save(state); state = new cn.saodg.infrastructure.persistence.ShardedNbtStore(directory.resolve("state.nbt")).load();
        var service = new RewardService(null, state, () -> {}, () -> true, (RewardTransactionPort) null);
        assertEquals(personal, service.offers(FIRST));
        assertEquals(10000, service.offers(SECOND).size());
        assertTrue(service.hudOffers(NEWCOMER, currentRun).isEmpty());

        var expected = new ArrayList<RewardOperation>();
        expected.add(personal.get(28));
        IntStream.range(0, 28).filter(i -> i % 5 != 0).limit(19).mapToObj(personal::get).forEach(expected::add);
        assertEquals(expected, service.hudOffers(FIRST, currentRun));
        assertEquals(personal.get(1), service.hudOffers(FIRST, null).get(0));

        // Record actual operation lookups and reject a scan of the primary ledger.
        var reads = new ArrayList<UUID>();
        var lookupOnly = new LinkedHashMap<UUID, RewardOperation>() {
            @Override public RewardOperation get(Object key) { reads.add((UUID) key); return super.get(key); }
            @Override public Collection<RewardOperation> values() { throw new AssertionError("HUD scanned the reward ledger"); }
        };
        saved.forEach(tag -> {
            UUID id = ((CompoundTag) tag).getUUID("id");
            lookupOnly.put(id, service.operation(id));
        });
        var operations = RewardService.class.getDeclaredField("operations");
        operations.setAccessible(true);
        operations.set(service, lookupOnly);
        assertEquals(expected, service.hudOffers(FIRST, currentRun));
        assertEquals(personal.stream().filter(offer -> offer.state() != RewardOperation.State.CONFIRMED)
                .map(RewardOperation::id).toList(), reads);
        reads.clear();
        assertTrue(service.hudOffers(NEWCOMER, currentRun).isEmpty());
        assertTrue(reads.isEmpty());
    }

    private static CompoundTag completion(int sequence, UUID player) {
        var result = new CompoundTag();
        result.putUUID("id", new UUID(4, sequence));
        var member = new CompoundTag();
        member.putUUID("id", player);
        var members = new ListTag();
        members.add(member);
        result.put("members", members);
        return result;
    }

    private static RewardOperation offer(int sequence, UUID run, UUID player, boolean confirmed) {
        var payload = new RewardPayload("test", "base", List.of(), 1, 0);
        return new RewardOperation(new UUID(5, sequence), run, player, RewardOperation.Kind.BASE, Map.of("base", payload),
                confirmed ? RewardOperation.State.CONFIRMED : RewardOperation.State.OFFERED, confirmed ? "base" : "", confirmed ? 1 : 0);
    }
}
