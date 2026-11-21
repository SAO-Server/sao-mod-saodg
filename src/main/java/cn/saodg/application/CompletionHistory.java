package cn.saodg.application;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-thread index of the append-only completion ledger, in journal order. */
final class CompletionHistory {
    record Entry(CompoundTag result, CompoundTag member) {}

    private final Set<UUID> runIds = new HashSet<>();
    private final Map<UUID, List<Entry>> byMember = new HashMap<>();

    CompletionHistory(CompoundTag state) {
        for (Tag value : state.getList("prototype_results", Tag.TAG_COMPOUND)) { index((CompoundTag) value); }
    }

    boolean contains(UUID run) { return runIds.contains(run); }

    void index(CompoundTag result) {
        if (!runIds.add(result.getUUID("id"))) { return; }
        Set<UUID> seen = new HashSet<>();
        for (Tag value : result.getList("members", Tag.TAG_COMPOUND)) {
            var member = (CompoundTag) value;
            if (!member.hasUUID("id")) { continue; }
            UUID player = member.getUUID("id");
            if (seen.add(player)) { byMember.computeIfAbsent(player, ignored -> new ArrayList<>()).add(new Entry(result, member)); }
        }
    }

    List<Entry> recent(UUID player, int limit) {
        var entries = byMember.getOrDefault(player, List.of());
        var result = new ArrayList<Entry>(Math.min(entries.size(), limit));
        for (int i = entries.size() - 1; i >= 0 && result.size() < limit; i--) { result.add(entries.get(i)); }
        return result;
    }
}
