package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.content.DungeonContent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.util.*;

/** Persisted scalar state; server/world/entity objects belong only to runtime services. */
public final class RunRecord {
    public long dimensionNumber;
    public boolean dimensionCreated;
    public boolean dimensionDisposing;
    public net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimensionKey() {
        return cn.saodg.platform.forge.InstanceServiceDimension.key(dimensionNumber);
    }
    public final UUID id;
    public final int slot;
    public final List<UUID> members;
    public final boolean background;
    public final List<Region> regions;
    public final String dungeonId;
    public final String difficulty;
    public final String contentHash;
    public final String definitionJson;
    public final long seed;
    public final long targetTicks;
    public final long limitTicks;
    public RunPhase phase = RunPhase.GENERATING;
    public long revision;
    public long elapsed;
    public String reason = "";
    public final Set<UUID> eliminated = new HashSet<>();
    public final Set<Integer> completed = new HashSet<>();
    /** Resolved failed puzzle rooms; never count these as solved. */
    public final Set<Integer> failedPuzzles = new HashSet<>();
    /** Optional motor-to-delta challenges, each sealed once independently of the Y room solve. */
    public final Set<Integer> circuitBonuses = new HashSet<>();
    /** Exact versioned question/option seed and progress; bonuses derive from each room's two latched bits. */
    public final Map<Integer, cn.saodg.domain.puzzle.MathChallenge> mathChallenges = new HashMap<>();
    public int mathBonuses() { return mathChallenges.values().stream().mapToInt(cn.saodg.domain.puzzle.MathChallenge::bonuses).sum(); }
    public final Set<Integer> discovered = new HashSet<>();
    public final Set<String> secrets = new HashSet<>();
    /** First decoder only; reading remains distinct from a confirmed discovery/action. */
    public final Map<String, UUID> secretReaders = new HashMap<>();
    public final Set<Long> openedLootChests = new HashSet<>();
    public cn.saodg.domain.exploration.EventSettings eventSettings = cn.saodg.domain.exploration.EventSettings.LEGACY;
    public boolean interactiveEvents;
    public final Set<Integer> eventClears = new HashSet<>(), completedEvents = new HashSet<>();
    public final Map<Integer, Integer> eventRewardRounds = new HashMap<>();
    public int eventExperience() { return interactiveEvents ? completedEvents.stream().mapToInt(room -> eventSettings.rules().get(roomEvents.get(room)).experience() * eventRewardRounds.getOrDefault(room, 1)).sum() : 0; }
    public final Map<Integer, cn.saodg.domain.exploration.RoomEvent> roomEvents = new HashMap<>();
    public final Map<UUID, Integer> actions = new HashMap<>();
    private final Map<UUID, Set<String>> actionProofs = new HashMap<>();
    public final Map<UUID, Long> present = new HashMap<>();
    public final Map<UUID, CompoundTag> memberProfiles = new HashMap<>();
    public final Map<UUID, String> displayNames = new HashMap<>();
    public int deaths;
    public int keys;
    public int routePolicy;
    public final Set<Integer> openedRouteDoors = new HashSet<>();
    public final Map<Integer, UUID> pendingKeys = new HashMap<>();
    /** Completed rooms whose key has actually been collected (legacy journals have no pending keys). */
    public Set<Integer> availableKeyRooms() {
        var available = new HashSet<>(completed); available.removeAll(pendingKeys.keySet()); return available;
    }
    public boolean bossGateOpened;
    public boolean rewardsEnabled;
    public cn.saodg.domain.reward.RewardTuning rewardTuning = cn.saodg.domain.reward.RewardTuning.DEFAULT;
    public cn.saodg.domain.encounter.EncounterTuning encounterTuning = cn.saodg.domain.encounter.EncounterTuning.DEFAULT;
    public boolean vanillaEnemies;
    public boolean nativeEntities;
    public boolean legacyKillObjectives = true;
    public int nativeExperienceReserved;
    public final Map<UUID, UUID> nativeExperienceLinks = new HashMap<>();
    public String rewardPort = "saodg:native";
    public String rewardProfile = "";
    public int participationVersion = 2;
    public final Map<UUID, ManagedEntity> managed = new LinkedHashMap<>();
    public final Map<UUID, CompanionLease> companions = new LinkedHashMap<>();
    public final Map<UUID, ProjectileLease> projectiles = new LinkedHashMap<>();
    public final Set<UUID> confirmedEnemyDeaths = new HashSet<>();
    public final Set<UUID> confirmedPlayerDeaths = new HashSet<>();
    public CompoundTag encounterDiagnostics = new CompoundTag();
    public record ManagedEntity(UUID id, UUID encounterId, int room, String entityType, boolean boss, boolean required, boolean miniboss, String equipmentHash) {
        public ManagedEntity(UUID id, UUID encounterId, int room, String entityType, boolean boss, boolean required, boolean miniboss) { this(id, encounterId, room, entityType, boss, required, miniboss, ""); }
        public ManagedEntity(UUID id, UUID encounterId, int room, String entityType, boolean boss, boolean required) { this(id, encounterId, room, entityType, boss, required, false); }
        public ManagedEntity(UUID id, UUID encounterId, int room, String entityType, boolean boss) { this(id, encounterId, room, entityType, boss, true); }
        public ManagedEntity {
            Objects.requireNonNull(id); Objects.requireNonNull(encounterId);
            if (equipmentHash == null || !equipmentHash.isEmpty() && (!equipmentHash.matches("[0-9a-f]{64}")
                    || !cn.saodg.domain.encounter.NativeEncounterIds.approved(entityType) && !cn.saodg.domain.encounter.RoomEnemyRoster.SUPPORT.contains(entityType))) { throw new IllegalArgumentException("invalid birth equipment fingerprint"); }
            if (room < 0 || room >= 36 || boss && !required || miniboss && (boss || !required) || entityType == null || !(entityType.startsWith("saodg:") || !boss && cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(entityType)
                    || cn.saodg.domain.encounter.NativeEncounterIds.approved(entityType) && boss == entityType.equals(cn.saodg.domain.encounter.NativeEncounterIds.FINAL_BOSS))) {
                throw new IllegalArgumentException("invalid managed entity registration");
            }
        }
    }

    public record Region(int room, Cell cell, int height, boolean bossArena, int stride, int baseY) {
        public Region(int room, Cell cell, int height, boolean bossArena, int stride) { this(room, cell, height, bossArena, stride, 64); }
        public Region(int room, Cell cell, int height, boolean bossArena) { this(room, cell, height, bossArena, 48); }
        public Region(int room, Cell cell, int height) { this(room, cell, height, false); }
        public Region {
            if (room < 0 || room > 35 || (bossArena ? !Layout.reservedArenaCell(cell) && !cell.equals(new Cell(10, 2)) : cell.x() < 0 || cell.z() < 0 || cell.x() >= 6 || cell.z() >= 6)
                    || height < 8 || height > 48 || baseY < 24 || baseY > 64 || baseY + height < 72 || stride != 33 && stride != 48 && stride != 49) { throw new IllegalArgumentException("invalid placement region"); }
        }
    }

    public RunRecord(UUID id, int slot, List<UUID> members, Layout layout, DungeonContent.Snapshot snapshot,
                     DungeonContent.Definition definition, String difficulty) {
        this(id, slot, members, layout, snapshot, definition, difficulty, false);
    }

    public RunRecord(UUID id, int slot, List<UUID> members, Layout layout, DungeonContent.Snapshot snapshot,
                     DungeonContent.Definition definition, String difficulty, boolean background) {
        this(id, slot, members, layout.rooms().stream().flatMap(room -> room.occupied().stream()
                        .map(cell -> new Region(room.index(), cell, snapshot.rooms().get(room.definitionId()).height(), room.kind() == Layout.Kind.BOSS && room.origin().equals(Layout.BOSS_ARENA_ORIGIN), room.shape().stride(), snapshot.rooms().get(room.definitionId()).baseY()))).toList(),
                definition.id(), difficulty, snapshot.hash(), definition.json(), layout.seed(),
                definition.targets().get(difficulty), definition.limits().get(difficulty), background);
        routePolicy = 1;
    }

    private RunRecord(UUID id, int slot, List<UUID> members, List<Region> regions, String dungeonId,
                      String difficulty, String contentHash, String definitionJson, long seed, long targetTicks, long limitTicks, boolean background) {
        this.background = background;
        this.id = Objects.requireNonNull(id); this.slot = slot; this.members = List.copyOf(members); this.regions = List.copyOf(regions);
        this.dungeonId = dungeonId; this.difficulty = difficulty; this.contentHash = contentHash;
        this.definitionJson = definitionJson; this.seed = seed; this.targetTicks = targetTicks; this.limitTicks = limitTicks;
        if (slot < 0 || slot >= cn.saodg.domain.instance.SlotAllocator.CAPACITY || (background ? !members.isEmpty() : members.isEmpty()) || members.size() > 4 || new HashSet<>(members).size() != members.size()
                || regions.isEmpty() || regions.size() > 40 || regions.stream().map(Region::stride).distinct().count() != 1 || regions.stream().map(Region::cell).distinct().count() != regions.size()
                || targetTicks < 0 || limitTicks <= targetTicks) { throw new IllegalArgumentException("invalid run snapshot"); }
        var arena = regions.stream().filter(Region::bossArena).toList();
        if (!arena.isEmpty()) {
            var cells = arena.stream().map(Region::cell).collect(java.util.stream.Collectors.toSet());
            boolean single = cells.size() == 1 && (cells.contains(Layout.BOSS_ARENA_ORIGIN) || cells.contains(new Cell(9, 2)) || cells.contains(new Cell(10, 2)));
            boolean square = cells.equals(Set.of(Layout.BOSS_ARENA_ORIGIN, Layout.BOSS_ARENA_ORIGIN.add(1, 0), Layout.BOSS_ARENA_ORIGIN.add(0, 1), Layout.BOSS_ARENA_ORIGIN.add(1, 1)));
            int owner = arena.get(0).room();
            if ((!single && !square) || arena.stream().anyMatch(region -> region.room() != owner)
                    || regions.stream().anyMatch(region -> region.room() == owner && !region.bossArena())) {
                throw new IllegalArgumentException("invalid detached arena ownership/footprint");
            }
        }
        for (Region region : regions) {
            if (regions.stream().anyMatch(other -> other.room() == region.room()
                    && (other.baseY() != region.baseY() || other.height() != region.height()))) {
                throw new IllegalArgumentException("inconsistent logical room extent");
            }
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id); tag.putInt("slot", slot);
        tag.putString("dungeon", dungeonId); tag.putString("difficulty", difficulty); tag.putString("content_hash", contentHash);
        tag.putString("definition", definitionJson); tag.putLong("seed", seed);
        tag.putLong("target_ticks", targetTicks); tag.putLong("limit_ticks", limitTicks);
        tag.putString("phase", phase.name()); tag.putLong("revision", revision); tag.putLong("elapsed", elapsed);
        if (dimensionNumber != 0) {
            tag.putLong("dimension_number", dimensionNumber);
            tag.putBoolean("dimension_created", dimensionCreated);
            tag.putBoolean("dimension_disposing", dimensionDisposing);
        }
        tag.putString("reason", reason); tag.putInt("deaths", deaths); tag.putInt("keys", keys);
        tag.putInt("route_policy", routePolicy);
        tag.putIntArray("opened_route_doors", openedRouteDoors.stream().mapToInt(Integer::intValue).sorted().toArray());
        ListTag keyList = new ListTag();
        pendingKeys.forEach((room, id) -> { var key = new CompoundTag(); key.putInt("room", room); key.putUUID("entity", id); keyList.add(key); });
        tag.put("pending_keys", keyList);
        tag.putBoolean("boss_gate_opened", bossGateOpened);
        tag.putBoolean("rewards_enabled", rewardsEnabled);
        tag.putBoolean("background", background);
        tag.put("reward_tuning", RewardTuningCodec.save(rewardTuning));
        tag.put("encounter_tuning", EncounterTuningCodec.save(encounterTuning));
        tag.putBoolean("vanilla_enemies", vanillaEnemies);
        tag.putBoolean("native_entities", nativeEntities);
        tag.putBoolean("legacy_kill_objectives", legacyKillObjectives);
        tag.putInt("native_xp_reserved", nativeExperienceReserved);
        tag.putString("reward_port", rewardPort);
        tag.putString("reward_profile", rewardProfile);
        tag.putInt("participation_version", participationVersion);
        ListTag entities = new ListTag();
        for (ManagedEntity entity : managed.values()) {
            CompoundTag entry = new CompoundTag(); entry.putUUID("id", entity.id()); entry.putUUID("encounter", entity.encounterId());
            entry.putInt("room", entity.room()); entry.putString("type", entity.entityType()); entry.putBoolean("boss", entity.boss());
            entry.putBoolean("required", entity.required());
            entry.putBoolean("miniboss", entity.miniboss());
            if (!entity.equipmentHash().isEmpty()) { entry.putString("spawn_equipment_hash", entity.equipmentHash()); }
            entry.putBoolean("confirmed_dead", confirmedEnemyDeaths.contains(entity.id())); entities.add(entry);
            if (nativeExperienceLinks.containsKey(entity.id())) { entry.putUUID("native_xp", nativeExperienceLinks.get(entity.id())); }
        }
        tag.put("managed_entities", entities); tag.put("encounters", encounterDiagnostics.copy());
        ListTag companionList = new ListTag(); companions.values().forEach(lease -> companionList.add(lease.save())); tag.put("companions", companionList);
        ListTag projectileList = new ListTag(); projectiles.values().forEach(lease -> projectileList.add(lease.save())); tag.put("projectiles", projectileList);
        ListTag roster = new ListTag();
        for (UUID player : members) {
            CompoundTag member = new CompoundTag(); member.putUUID("id", player);
            member.putBoolean("eliminated", eliminated.contains(player));
            member.putBoolean("confirmed_dead", confirmedPlayerDeaths.contains(player));
            member.putLong("present", present.getOrDefault(player, 0L)); member.putInt("actions", actions.getOrDefault(player, 0)); roster.add(member);
            ListTag proofs = new ListTag(); actionProofs.getOrDefault(player, Set.of()).stream().sorted().forEach(value -> proofs.add(StringTag.valueOf(value))); member.put("action_proofs", proofs);
            member.putString("display_name", displayNames.getOrDefault(player, player.toString().substring(0, 8)));
            if (memberProfiles.containsKey(player)) { member.put("profile", memberProfiles.get(player).copy()); }
        }
        tag.put("members", roster);
        ListTag manifest = new ListTag();
        for (Region region : regions) {
            CompoundTag entry = new CompoundTag(); entry.putInt("room", region.room()); entry.putInt("stride", region.stride());
            if (region.bossArena()) { entry.putBoolean("boss_arena", true); }
            entry.putInt("x", region.cell().x()); entry.putInt("z", region.cell().z()); entry.putInt("height", region.height()); entry.putInt("base_y", region.baseY()); manifest.add(entry);
        }
        tag.put("regions", manifest);
        tag.putIntArray("completed", completed.stream().mapToInt(Integer::intValue).sorted().toArray());
        tag.putIntArray("failed_puzzles", failedPuzzles.stream().mapToInt(Integer::intValue).sorted().toArray());
        tag.putIntArray("circuit_bonuses", circuitBonuses.stream().mapToInt(Integer::intValue).sorted().toArray());
        ListTag math = new ListTag();
        mathChallenges.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var value = MathChallengeCodec.save(entry.getValue()); value.putInt("room", entry.getKey()); math.add(value);
        });
        tag.put("math_challenges", math);
        tag.putIntArray("discovered", discovered.stream().mapToInt(Integer::intValue).sorted().toArray());
        ListTag secretList = new ListTag(); secrets.stream().sorted().forEach(s -> secretList.add(StringTag.valueOf(s))); tag.put("secrets", secretList);
        var readers = new ListTag();
        secretReaders.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var value = new CompoundTag(); value.putString("secret", entry.getKey()); value.putUUID("reader", entry.getValue()); readers.add(value);
        });
        tag.put("secret_readers", readers);
        tag.putLongArray("opened_loot_chests", openedLootChests.stream().sorted().mapToLong(Long::longValue).toArray());
        var events = new ListTag();
        roomEvents.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var value = new CompoundTag(); value.putInt("room", entry.getKey()); value.putString("event", entry.getValue().name()); events.add(value);
        });
        tag.put("room_events", events);
        var rounds = new CompoundTag(); eventRewardRounds.forEach((room, count) -> rounds.putInt(Integer.toString(room), count));
        tag.put("event_reward_rounds", rounds);
        if (interactiveEvents) {
            tag.put("event_settings", EventSettingsCodec.save(eventSettings));
            tag.putIntArray("event_clears", eventClears.stream().mapToInt(Integer::intValue).sorted().toArray());
            tag.putIntArray("completed_events", completedEvents.stream().mapToInt(Integer::intValue).sorted().toArray());
        }
        return tag;
    }

    public boolean recordAction(UUID player, String proof) {
        if (!members.contains(player) || proof == null || !proof.matches("[a-z0-9_:./-]{1,128}")) { throw new IllegalArgumentException("invalid participation proof"); }
        Set<String> proofs = actionProofs.computeIfAbsent(player, ignored -> new HashSet<>());
        if (proofs.size() >= 1024 || !proofs.add(proof)) { return false; }
        actions.merge(player, 1, Math::addExact); return true;
    }

    public static int regionStride(CompoundTag tag) {
        if (!tag.contains("stride")) { return 48; }
        if (!tag.contains("stride", Tag.TAG_INT) || tag.getInt("stride") != 33 && tag.getInt("stride") != 48 && tag.getInt("stride") != 49) {
            throw new IllegalArgumentException("invalid placement stride");
        }
        return tag.getInt("stride");
    }

    public static int regionBaseY(CompoundTag tag) {
        if (!tag.contains("base_y")) { return 64; }
        if (!tag.contains("base_y", Tag.TAG_INT)) { throw new IllegalArgumentException("invalid region base_y type"); }
        return tag.getInt("base_y");
    }
    public static RunRecord load(CompoundTag tag) throws IOException {
        try {
            if (!tag.hasUUID("id") || !tag.contains("slot", Tag.TAG_INT) || !tag.contains("phase", Tag.TAG_STRING)) {
                throw new IllegalArgumentException("missing run identity/phase");
            }
            if (tag.contains("background") && (!tag.contains("background", Tag.TAG_BYTE)
                    || tag.getByte("background") < 0 || tag.getByte("background") > 1)) {
                throw new IllegalArgumentException("invalid background flag");
            }
            List<UUID> members = new ArrayList<>();
            for (Tag entry : tag.getList("members", Tag.TAG_COMPOUND)) {
                CompoundTag member = (CompoundTag) entry;
                if (!member.hasUUID("id")) { throw new IllegalArgumentException("missing member id"); }
                members.add(member.getUUID("id"));
            }
            List<Region> regions = new ArrayList<>();
            var manifest = tag.getList("regions", Tag.TAG_COMPOUND);
            long bases = manifest.stream().filter(value -> ((CompoundTag) value).contains("base_y")).count();
            if (bases != 0 && bases != manifest.size()) { throw new IllegalArgumentException("partly missing placement base_y"); }
            for (Tag entry : tag.getList("regions", Tag.TAG_COMPOUND)) {
                CompoundTag region = (CompoundTag) entry;
                if (region.contains("boss_arena") && (!region.contains("boss_arena", Tag.TAG_BYTE) || region.getByte("boss_arena") != 1)) { throw new IllegalArgumentException("invalid boss arena manifest flag"); }
                regions.add(new Region(region.getInt("room"), new Cell(region.getInt("x"), region.getInt("z")), region.getInt("height"), region.getBoolean("boss_arena"), regionStride(region), regionBaseY(region)));
            }
            RunRecord run = new RunRecord(tag.getUUID("id"), tag.getInt("slot"), members, regions, tag.getString("dungeon"),
                    tag.getString("difficulty"), tag.getString("content_hash"), tag.getString("definition"), tag.getLong("seed"),
                    tag.getLong("target_ticks"), tag.getLong("limit_ticks"), tag.getBoolean("background"));
            run.phase = RunPhase.valueOf(tag.getString("phase")); run.revision = tag.getLong("revision");
            if (tag.contains("dimension_number")) {
                if (!tag.contains("dimension_number", Tag.TAG_LONG) || tag.getLong("dimension_number") <= 0
                        || !tag.contains("dimension_created", Tag.TAG_BYTE) || !tag.contains("dimension_disposing", Tag.TAG_BYTE)) {
                    throw new IllegalArgumentException("invalid temporary dungeon dimension");
                }
                run.dimensionNumber = tag.getLong("dimension_number");
                run.dimensionCreated = tag.getBoolean("dimension_created");
                run.dimensionDisposing = tag.getBoolean("dimension_disposing");
            }
            run.elapsed = tag.getLong("elapsed"); run.reason = tag.getString("reason");
            run.deaths = tag.getInt("deaths"); run.keys = tag.getInt("keys");
            if (tag.contains("route_policy")) {
                if (!tag.contains("route_policy", Tag.TAG_INT) || tag.getInt("route_policy") < 0 || tag.getInt("route_policy") > 1
                        || !tag.contains("opened_route_doors", Tag.TAG_INT_ARRAY)) { throw new IllegalArgumentException("unknown/corrupt route policy"); }
                run.routePolicy = tag.getInt("route_policy");
                for (int door : tag.getIntArray("opened_route_doors")) {
                    if (door < 0 || door >= 35 || !run.openedRouteDoors.add(door)) { throw new IllegalArgumentException("invalid/duplicate route door"); }
                }
                if (run.routePolicy == 0 && !run.openedRouteDoors.isEmpty()) { throw new IllegalArgumentException("legacy route cannot contain new doors"); }
            } else if (tag.contains("opened_route_doors")) { throw new IllegalArgumentException("route doors require an explicit policy"); }
            run.bossGateOpened = tag.getBoolean("boss_gate_opened"); run.encounterDiagnostics = tag.getCompound("encounters").copy();
            run.rewardsEnabled = tag.getBoolean("rewards_enabled");
            if (tag.contains("reward_tuning")) {
                if (!tag.contains("reward_tuning", Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("invalid reward tuning"); }
                run.rewardTuning = RewardTuningCodec.load(tag.getCompound("reward_tuning"));
            }
            if (tag.contains("vanilla_enemies") && (!tag.contains("vanilla_enemies", Tag.TAG_BYTE)
                    || tag.getByte("vanilla_enemies") < 0 || tag.getByte("vanilla_enemies") > 1)) { throw new IllegalArgumentException("invalid frozen vanilla enemy policy"); }
            if (tag.contains("encounter_tuning")) {
                if (!tag.contains("encounter_tuning", Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("invalid encounter tuning"); }
                run.encounterTuning = EncounterTuningCodec.load(tag.getCompound("encounter_tuning"));
            }
            run.vanillaEnemies = tag.getBoolean("vanilla_enemies");
            if (tag.contains("native_entities") && (!tag.contains("native_entities", Tag.TAG_BYTE) || tag.getByte("native_entities") < 0 || tag.getByte("native_entities") > 1)) { throw new IllegalArgumentException("invalid native roster policy"); }
            run.nativeEntities = tag.getBoolean("native_entities");
            if (tag.contains("legacy_kill_objectives") && (!tag.contains("legacy_kill_objectives", Tag.TAG_BYTE)
                    || tag.getByte("legacy_kill_objectives") < 0 || tag.getByte("legacy_kill_objectives") > 1)) { throw new IllegalArgumentException("invalid legacy kill policy"); }
            run.legacyKillObjectives = !tag.contains("legacy_kill_objectives") || tag.getBoolean("legacy_kill_objectives");
            run.rewardPort = tag.contains("reward_port", Tag.TAG_STRING) ? tag.getString("reward_port") : "saodg:native";
            if (tag.contains("reward_profile") && (!tag.contains("reward_profile", Tag.TAG_STRING)
                    || !tag.getString("reward_profile").isEmpty() && !tag.getString("reward_profile").matches("[a-z0-9_.-]+:[a-z0-9_/.-]+"))) { throw new IllegalArgumentException("invalid frozen reward profile"); }
            run.rewardProfile = tag.getString("reward_profile");
            if (!run.rewardPort.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) { throw new IllegalArgumentException("invalid run reward owner"); }
            run.participationVersion = tag.contains("participation_version", Tag.TAG_INT) ? tag.getInt("participation_version") : 1;
            if (run.participationVersion < 1 || run.participationVersion > 2) { throw new IllegalArgumentException("unknown participation evidence version"); }
            if (tag.contains("companions")) {
                RewardCodec.requireList(tag, "companions"); Set<UUID> active = new HashSet<>();
                for (Tag value : tag.getList("companions", Tag.TAG_COMPOUND)) {
                    CompanionLease lease = CompanionLease.load((CompoundTag) value);
                    if (!members.contains(lease.binding.owner()) || run.companions.size() >= 128 || run.companions.put(lease.id, lease) != null
                            || lease.state != CompanionLease.State.CONFIRMED && !active.add(lease.binding.entity())) { throw new IllegalArgumentException("invalid/duplicate companion lease"); }
                }
            }
            if (tag.contains("native_xp_reserved")) {
                if (!tag.contains("native_xp_reserved", Tag.TAG_INT) || tag.getInt("native_xp_reserved") < 0 || tag.getInt("native_xp_reserved") > 512) { throw new IllegalArgumentException("invalid native XP reservation"); }
                run.nativeExperienceReserved = tag.getInt("native_xp_reserved");
            }
            Set<UUID> nativeXpIds = new HashSet<>();
            if (tag.contains("managed_entities")) { RewardCodec.requireList(tag, "managed_entities"); }
            for (Tag value : tag.getList("managed_entities", Tag.TAG_COMPOUND)) {
                CompoundTag entry = (CompoundTag) value;
                if (entry.contains("required") && (!entry.contains("required", Tag.TAG_BYTE) || entry.getByte("required") < 0 || entry.getByte("required") > 1)) { throw new IllegalArgumentException("invalid required enemy flag"); }
                if (entry.contains("miniboss") && (!entry.contains("miniboss", Tag.TAG_BYTE) || entry.getByte("miniboss") < 0 || entry.getByte("miniboss") > 1)) { throw new IllegalArgumentException("invalid miniboss enemy flag"); }
                if (entry.contains("spawn_equipment_hash") && !entry.contains("spawn_equipment_hash", Tag.TAG_STRING)) { throw new IllegalArgumentException("invalid birth equipment fingerprint type"); }
                ManagedEntity entity = new ManagedEntity(entry.getUUID("id"), entry.getUUID("encounter"), entry.getInt("room"), entry.getString("type"), entry.getBoolean("boss"), !entry.contains("required") || entry.getBoolean("required"), entry.getBoolean("miniboss"), entry.getString("spawn_equipment_hash"));
                if (cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(entity.entityType()) && !run.vanillaEnemies) { throw new IllegalArgumentException("vanilla enemy requires its frozen policy"); }
                if (cn.saodg.domain.encounter.NativeEncounterIds.approved(entity.entityType()) && !run.nativeEntities) { throw new IllegalArgumentException("native enemy requires its frozen roster policy"); }
                if (members.contains(entity.id()) || run.managed.size() >= 512 || run.managed.put(entity.id(), entity) != null) { throw new IllegalArgumentException("duplicate/excess managed entities"); }
                if (entry.getBoolean("confirmed_dead")) { run.confirmedEnemyDeaths.add(entity.id()); }
                if (entry.contains("native_xp")) {
                    if (!entry.hasUUID("native_xp") || !entry.contains("confirmed_dead", Tag.TAG_BYTE) || entry.getByte("confirmed_dead") != 1
                            || !run.confirmedEnemyDeaths.contains(entity.id()) || !nativeXpIds.add(entry.getUUID("native_xp"))) { throw new IllegalArgumentException("invalid/duplicate native XP death link"); }
                    run.nativeExperienceLinks.put(entity.id(), entry.getUUID("native_xp"));
                }
            }
            if (run.revision < 0 || run.elapsed < 0 || run.deaths < 0 || run.keys < 0) { throw new IllegalArgumentException("negative counters"); }
            for (Tag entry : tag.getList("members", Tag.TAG_COMPOUND)) {
                CompoundTag member = (CompoundTag) entry; UUID id = member.getUUID("id");
                if (member.getBoolean("eliminated")) { run.eliminated.add(id); }
                if (member.getBoolean("confirmed_dead")) { run.confirmedPlayerDeaths.add(id); }
                if (member.getLong("present") < 0 || member.getInt("actions") < 0) { throw new IllegalArgumentException("invalid participation"); }
                run.present.put(id, member.getLong("present")); run.actions.put(id, member.getInt("actions"));
                if (member.contains("action_proofs")) {
                    if (!(member.get("action_proofs") instanceof ListTag proofs) || proofs.size() > 1024
                            || (!proofs.isEmpty() && proofs.getElementType() != Tag.TAG_STRING)) { throw new IllegalArgumentException("invalid action proof list"); }
                    Set<String> loaded = new HashSet<>();
                    for (Tag proof : proofs) {
                        if (!proof.getAsString().matches("[a-z0-9_:./-]{1,128}") || !loaded.add(proof.getAsString())) { throw new IllegalArgumentException("invalid/duplicate action proof"); }
                    }
                    if (loaded.size() > member.getInt("actions")) { throw new IllegalArgumentException("action counter below proof count"); }
                    run.actionProofs.put(id, loaded);
                }
                run.displayNames.put(id, member.getString("display_name"));
                if (member.contains("profile", Tag.TAG_COMPOUND)) { run.memberProfiles.put(id, member.getCompound("profile").copy()); }
            }
            for (int i : tag.getIntArray("completed")) { run.completed.add(i); }
            if (tag.contains("failed_puzzles")) {
                if (!tag.contains("failed_puzzles", Tag.TAG_INT_ARRAY)) { throw new IllegalArgumentException("invalid failed puzzles type"); }
                for (int i : tag.getIntArray("failed_puzzles")) {
                    if (!run.completed.contains(i) || regions.stream().noneMatch(region -> region.room() == i)
                            || !run.failedPuzzles.add(i)) { throw new IllegalArgumentException("invalid/duplicate failed puzzle room"); }
                }
            }
            if (tag.contains("circuit_bonuses")) {
                if (!tag.contains("circuit_bonuses", Tag.TAG_INT_ARRAY)) { throw new IllegalArgumentException("invalid circuit bonuses type"); }
                for (int i : tag.getIntArray("circuit_bonuses")) {
                    if (!run.completed.contains(i) || run.failedPuzzles.contains(i) || regions.stream().noneMatch(region -> region.room() == i)
                            || !run.circuitBonuses.add(i)) { throw new IllegalArgumentException("invalid/duplicate circuit bonus room"); }
                }
            }
            if (tag.contains("math_challenges")) {
                RewardCodec.requireList(tag, "math_challenges");
                if (tag.getList("math_challenges", Tag.TAG_COMPOUND).size() > 36) { throw new IllegalArgumentException("too many math rooms"); }
                for (Tag value : tag.getList("math_challenges", Tag.TAG_COMPOUND)) {
                    var entry = (CompoundTag) value;
                    var challenge = MathChallengeCodec.load(entry); int room = entry.getInt("room");
                    if (!entry.contains("room", Tag.TAG_INT) || regions.stream().noneMatch(region -> region.room() == room)
                            || run.failedPuzzles.contains(room) || challenge.completed() != run.completed.contains(room)
                            || run.mathChallenges.putIfAbsent(room, challenge) != null) { throw new IllegalArgumentException("invalid/duplicate math room"); }
                }
            }
            if (tag.contains("pending_keys")) {
                RewardCodec.requireList(tag, "pending_keys");
                for (Tag value : tag.getList("pending_keys", Tag.TAG_COMPOUND)) {
                    var key = (CompoundTag) value;
                    if (!key.contains("room", Tag.TAG_INT) || !key.hasUUID("entity") || !run.completed.contains(key.getInt("room"))
                            || regions.stream().noneMatch(region -> region.room() == key.getInt("room"))
                            || run.managed.containsKey(key.getUUID("entity")) || members.contains(key.getUUID("entity"))
                            || run.pendingKeys.containsValue(key.getUUID("entity")) || run.pendingKeys.put(key.getInt("room"), key.getUUID("entity")) != null) {
                        throw new IllegalArgumentException("invalid/duplicate pending key");
                    }
                }
            }
            for (int i : tag.getIntArray("discovered")) { run.discovered.add(i); }
            for (Tag entry : tag.getList("secrets", Tag.TAG_STRING)) { run.secrets.add(entry.getAsString()); }
            if (tag.contains("opened_loot_chests")) {
                if (!tag.contains("opened_loot_chests", Tag.TAG_LONG_ARRAY) || tag.getLongArray("opened_loot_chests").length > 4096) { throw new IllegalArgumentException("invalid loot chest receipts"); }
                for (long position : tag.getLongArray("opened_loot_chests")) {
                    if (!run.openedLootChests.add(position)) { throw new IllegalArgumentException("duplicate loot chest receipt"); }
                }
            }
            if (tag.contains("secret_readers")) {
                RewardCodec.requireList(tag, "secret_readers");
                for (Tag entry : tag.getList("secret_readers", Tag.TAG_COMPOUND)) {
                    var value = (CompoundTag) entry; String key = value.getString("secret");
                    if (!key.matches("(?:[0-9]|[12][0-9]|3[0-5]):(?:[0-9]|[12][0-9]|3[01])")
                            || !value.hasUUID("reader") || !members.contains(value.getUUID("reader"))
                            || regions.stream().noneMatch(region -> region.room() == Integer.parseInt(key.split(":")[0]))
                            || run.secretReaders.putIfAbsent(key, value.getUUID("reader")) != null) {
                        throw new IllegalArgumentException("invalid/duplicate secret reader");
                    }
                }
            }
            if (tag.contains("event_settings")) {
                if (!tag.contains("event_settings", Tag.TAG_COMPOUND) || !tag.contains("event_clears", Tag.TAG_INT_ARRAY) || !tag.contains("completed_events", Tag.TAG_INT_ARRAY)) { throw new IllegalArgumentException("missing event state"); }
                run.interactiveEvents = true; run.eventSettings = EventSettingsCodec.load(tag.getCompound("event_settings"));
                for (int room : tag.getIntArray("event_clears")) {
                    if (regions.stream().noneMatch(region -> region.room() == room) || !run.eventClears.add(room)) { throw new IllegalArgumentException("invalid event clear"); }
                }
                for (int room : tag.getIntArray("completed_events")) { if (!run.completedEvents.add(room)) { throw new IllegalArgumentException("duplicate completed event"); } }
            }
            if (tag.contains("room_events")) {
                RewardCodec.requireList(tag, "room_events");
                for (Tag entry : tag.getList("room_events", Tag.TAG_COMPOUND)) {
                    var value = (CompoundTag) entry; int room = value.getInt("room");
                    if (!value.contains("room", Tag.TAG_INT) || !(run.completed.contains(room) || run.eventClears.contains(room))
                            || regions.stream().noneMatch(region -> region.room() == room)
                            || run.roomEvents.putIfAbsent(room, cn.saodg.domain.exploration.RoomEvent.valueOf(value.getString("event"))) != null) {
                        throw new IllegalArgumentException("invalid/duplicate room event");
                    }
                }
                if (run.roomEvents.values().stream().filter(event -> event != cn.saodg.domain.exploration.RoomEvent.NONE).count() > (run.interactiveEvents ? run.eventSettings.maximum() : 3)) {
                    throw new IllegalArgumentException("too many room events");
                }
            }
            if (tag.contains("event_reward_rounds")) {
                if (!tag.contains("event_reward_rounds", Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("invalid event rounds"); }
                var rounds = tag.getCompound("event_reward_rounds");
                for (String key : rounds.getAllKeys()) {
                    int room = Integer.parseInt(key); int count = rounds.getInt(key);
                    if (!rounds.contains(key, Tag.TAG_INT) || count < 1 || count > 3 || !run.completedEvents.contains(room)
                            || run.roomEvents.get(room) != cn.saodg.domain.exploration.RoomEvent.GARRISON) { throw new IllegalArgumentException("invalid event round proof"); }
                    run.eventRewardRounds.put(room, count);
                }
            }
            if (run.interactiveEvents && (run.completedEvents.stream().anyMatch(room -> !run.eventClears.contains(room) || !run.roomEvents.containsKey(room) || run.roomEvents.get(room) == cn.saodg.domain.exploration.RoomEvent.NONE)
                    || run.eventClears.stream().anyMatch(room -> !run.roomEvents.containsKey(room)))) { throw new IllegalArgumentException("inconsistent event completion"); }
            if (run.interactiveEvents && run.roomEvents.entrySet().stream().anyMatch(entry -> entry.getValue() != cn.saodg.domain.exploration.RoomEvent.NONE
                    && (!run.eventSettings.rules().get(entry.getValue()).enabled()
                    || run.eventSettings.rules().get(entry.getValue()).required() && run.completed.contains(entry.getKey()) && !run.completedEvents.contains(entry.getKey())))) {
                throw new IllegalArgumentException("event policy/completion mismatch");
            }
            if (tag.contains("projectiles")) {
                RewardCodec.requireList(tag, "projectiles");
                for (Tag value : tag.getList("projectiles", Tag.TAG_COMPOUND)) {
                    ProjectileLease lease = ProjectileLease.load((CompoundTag) value);
                    if (run.projectiles.size() >= 16384 || run.projectiles.put(lease.id, lease) != null || members.contains(lease.id) || run.managed.containsKey(lease.id)
                            || lease.player != null && !members.contains(lease.player) || run.companions.values().stream().anyMatch(companion -> companion.binding.entity().equals(lease.id))) {
                        throw new IllegalArgumentException("invalid/duplicate projectile identity");
                    }
                }
                for (var lease : run.projectiles.values()) {
                    UUID parent = lease.parent; Set<UUID> visited = new HashSet<>(); visited.add(lease.id); int depth = 0;
                    while (run.projectiles.containsKey(parent)) {
                        if (!visited.add(parent) || ++depth > 8 || !Objects.equals(lease.player, run.projectiles.get(parent).player)) { throw new IllegalArgumentException("invalid projectile parent chain"); }
                        parent = run.projectiles.get(parent).parent;
                    }
                    UUID rootParent = parent;
                    UUID actor = members.contains(rootParent) ? rootParent : run.companions.values().stream().filter(companion -> companion.purpose == CompanionLease.Purpose.INSTANCE
                            && companion.binding.entity().equals(rootParent)).map(companion -> companion.binding.owner()).findFirst().orElse(null);
                    if (!Objects.equals(actor, lease.player) || actor == null && !run.managed.containsKey(parent)) { throw new IllegalArgumentException("unknown projectile parent"); }
                    if (members.contains(rootParent) && lease.serverGift || !members.contains(rootParent) && lease.debitGroup != null) { throw new IllegalArgumentException("projectile debit source mismatch"); }
                }
            }
            if (run.background && (run.phase.isCombatTimed() || run.phase == RunPhase.SETTLING || run.rewardsEnabled
                    || !run.managed.isEmpty() || !run.companions.isEmpty() || !run.projectiles.isEmpty())) {
                throw new IllegalArgumentException("background instance contains gameplay state");
            }
            return run;
        } catch (RuntimeException error) { throw new IOException("corrupt run record preserved", error); }
    }
}
