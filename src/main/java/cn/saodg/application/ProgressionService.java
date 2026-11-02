package cn.saodg.application;

import cn.saodg.domain.progression.AdmissionRequirements.Route;
import cn.saodg.domain.progression.DungeonLevel;
import cn.saodg.domain.score.Score;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** An index of explicit, durably archived qualifications. Reward claiming does not create a second clear. */
public final class ProgressionService {
    public record Completion(UUID run, Route route, Set<UUID> eligible) {
        public Completion {
            eligible = Set.copyOf(eligible);
            if (run == null || route == null || eligible.size() > 4) { throw new IllegalArgumentException("invalid progression completion"); }
        }
    }
    public record Profile(boolean known, DungeonLevel level, String reason) {}
    private final Map<UUID, Completion> completions = new HashMap<>();
    private final Map<UUID, Map<Route, Integer>> clears = new HashMap<>();
    private final BooleanSupplier healthy;

    public ProgressionService(CompoundTag state, BooleanSupplier healthy) throws IOException {
        this.healthy = healthy;
        if (state.contains("prototype_results") && (!state.contains("prototype_results", Tag.TAG_LIST)
                || ((ListTag) state.get("prototype_results")).size() > 0 && ((ListTag) state.get("prototype_results")).getElementType() != Tag.TAG_COMPOUND)) {
            throw new IOException("corrupt completion ledger preserved");
        }
        var records = state.getList("prototype_results", Tag.TAG_COMPOUND);
        if (records.size() > 10000) { throw new IOException("completion ledger capacity exceeded"); }
        for (Tag record : records) {
            var value = (CompoundTag) record;
            if (value.contains("progression_schema")) { index(parse(value)); }
        }
    }

    /** Called only by confirmed boss completion, before the surrounding result checkpoint. */
    public static Completion certify(CompoundTag result) throws IOException {
        result.putInt("progression_schema", 1);
        for (Tag member : result.getList("members", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) member;
            entry.putBoolean("progression_eligible", result.getInt("participation_version") == 2
                    && Score.eligible(entry.getLong("present"), result.getLong("elapsed"), entry.getInt("actions")));
        }
        return parse(result);
    }
    static Completion parse(CompoundTag result) throws IOException {
        try {
            if (!result.contains("progression_schema", Tag.TAG_INT) || result.getInt("progression_schema") != 1
                    || !result.hasUUID("id") || !result.contains("result_type", Tag.TAG_STRING) || !result.getString("result_type").equals("prototype_completed")
                    || !result.contains("participation_version", Tag.TAG_INT) || result.getInt("participation_version") != 2
                    || !result.contains("elapsed", Tag.TAG_LONG) || result.getLong("elapsed") < 0
                    || !result.contains("dungeon", Tag.TAG_STRING) || !result.contains("difficulty", Tag.TAG_STRING)
                    || !result.contains("members", Tag.TAG_LIST)) { throw new IllegalArgumentException("invalid certified completion"); }
            var members = (ListTag) result.get("members");
            if (members.isEmpty() || members.size() > 4 || members.getElementType() != Tag.TAG_COMPOUND) { throw new IllegalArgumentException("invalid certified roster"); }
            Set<UUID> roster = new HashSet<>(), eligible = new HashSet<>();
            for (Tag member : members) {
                var entry = (CompoundTag) member;
                if (!entry.hasUUID("id") || !roster.add(entry.getUUID("id")) || !entry.contains("progression_eligible", Tag.TAG_BYTE)
                        || entry.getByte("progression_eligible") < 0 || entry.getByte("progression_eligible") > 1
                        || !entry.contains("present", Tag.TAG_LONG) || entry.getLong("present") < 0 || entry.getLong("present") > result.getLong("elapsed")
                        || !entry.contains("actions", Tag.TAG_INT) || entry.getInt("actions") < 0 || entry.getInt("actions") > 1024
                        || entry.getBoolean("progression_eligible") != Score.eligible(entry.getLong("present"), result.getLong("elapsed"), entry.getInt("actions"))) {
                    throw new IllegalArgumentException("invalid certified member");
                }
                if (entry.getBoolean("progression_eligible")) { eligible.add(entry.getUUID("id")); }
            }
            return new Completion(result.getUUID("id"), new Route(result.getString("dungeon"), result.getString("difficulty")), eligible);
        } catch (RuntimeException error) { throw new IOException("certified progression record corrupt; original preserved", error); }
    }
    /** Invoke after the shared checkpoint confirms; an identical replay is a no-op. */
    public void index(Completion completion) throws IOException {
        var previous = completions.get(completion.run);
        if (previous != null) {
            if (!previous.equals(completion)) { throw new IOException("conflicting completion identity preserved"); } return;
        }
        if (completions.size() >= 10000) { throw new IOException("progression index capacity exceeded"); }
        completions.put(completion.run, completion);
        for (UUID player : completion.eligible) { clears.computeIfAbsent(player, ignored -> new HashMap<>()).merge(completion.route, 1, Math::addExact); }
    }
    public int clears(UUID player, Route route) { return clears.getOrDefault(player, Map.of()).getOrDefault(route, 0); }
    public Profile profile(ServerPlayer player) {
        if (!healthy.getAsBoolean()) { return new Profile(false, null, "saodg.progression.unavailable"); }
        if (AssetGuard.frozen(player)) { return new Profile(false, null, "saodg.progression.pending"); }
        try {
            var root = player.getPersistentData();
            var persisted = compound(root, Player.PERSISTED_NBT_TAG); var own = compound(persisted, "saodg"); var progress = compound(own, "progress");
            if (progress.contains("dungeon_xp") && !progress.contains("dungeon_xp", Tag.TAG_LONG)) { throw new IllegalArgumentException("invalid dungeon XP type"); }
            return new Profile(true, DungeonLevel.of(progress.getLong("dungeon_xp")), "");
        } catch (RuntimeException error) { return new Profile(false, null, "saodg.progression.unavailable"); }
    }
    private static CompoundTag compound(CompoundTag parent, String key) {
        if (parent.contains(key) && !parent.contains(key, Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("invalid progression compound"); }
        return parent.getCompound(key);
    }
    public String rejection(ServerPlayer player, DungeonContent.Definition definition, String difficulty) {
        var access = definition.access().get(difficulty);
        if (access == null) { return "saodg.error.content"; }
        var profile = profile(player); if (!profile.known) { return profile.reason; }
        if (cn.saodg.platform.forge.SaodgConfig.REQUIRE_SAO_FLOORS.get()) {
            var settings = cn.saodg.platform.forge.SaodgConfig.DIFFICULTY.get(difficulty);
            if (settings == null) { return "saodg.error.content"; }
            var cleared = cn.saodg.integration.sao.SaoFloorProgress.cleared(player, settings.requiredFloor().get());
            if (!cleared.known()) { return "saodg.progression.floor_unavailable"; }
            if (!cleared.value()) { return "saodg.progression.floor_locked"; }
        }
        if (cn.saodg.platform.forge.SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get()) { return ""; }
        return switch (access.requirements().check(profile.level.level(), route -> clears(player.getUUID(), route))) {
            case NONE -> ""; case LEVEL -> "saodg.progression.level_locked"; case CLEARS -> "saodg.progression.clear_locked";
        };
    }
}
