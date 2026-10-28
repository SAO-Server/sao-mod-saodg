package cn.saodg.application;

import cn.saodg.domain.run.RunReview;
import cn.saodg.infrastructure.persistence.RunReviewCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared checkpoint owns durability. Staged reviews are not visible until that barrier confirms. */
public final class RunReviewLedger {
    private final CompoundTag state;
    private final Map<UUID, RunReview> records = new HashMap<>();
    private final Map<UUID, RunReview> pending = new LinkedHashMap<>();
    private final Map<UUID, List<RunReview>> byMember = new HashMap<>();
    public RunReviewLedger(CompoundTag state) throws IOException {
        this.state = state; RunReviewCodec.validateLedger(state);
        for (Tag value : state.getList("run_reviews", Tag.TAG_COMPOUND)) { index(RunReviewCodec.decode((CompoundTag) value)); }
    }
    public boolean contains(UUID id) { return records.containsKey(id) || pending.containsKey(id); }
    public int reserved() { return records.size() + pending.size(); }
    public void stage(RunReview review) throws IOException {
        var previous = records.getOrDefault(review.id(), pending.get(review.id()));
        if (previous != null) { if (!previous.equals(review)) { throw new IOException("conflicting run review identity"); } return; }
        if (reserved() >= 10000) { throw new IOException("saodg.reward.history_capacity"); }
        var list = state.getList("run_reviews", Tag.TAG_COMPOUND); list.add(RunReviewCodec.encode(review)); state.put("run_reviews", list); pending.put(review.id(), review);
    }
    public void checkpointConfirmed() { pending.values().forEach(this::index); pending.clear(); }
    public List<RunReview> recent(UUID player, int limit) {
        if (limit < 0 || limit > 100) { throw new IllegalArgumentException("invalid review page bound"); }
        var list = byMember.getOrDefault(player, List.of()); var result = new ArrayList<RunReview>();
        for (int i = list.size() - 1; i >= 0 && result.size() < limit; i--) { result.add(list.get(i)); }
        return List.copyOf(result);
    }
    private void index(RunReview review) {
        if (records.putIfAbsent(review.id(), review) != null) { return; }
        review.members().keySet().forEach(member -> byMember.computeIfAbsent(member, ignored -> new ArrayList<>()).add(review));
    }
}
