package cn.saodg.application;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.lobby.Lobby;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.content.ContentCatalog;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.infrastructure.persistence.DungeonWorldData;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.PlayerReturnConfirmation;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.TemporaryDungeonWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

/** All mutations run on the server thread. Critical barriers precede teleport and slot reuse. */
public final class InstanceService {
    private static final Map<MinecraftServer, InstanceService> SERVICES = new IdentityHashMap<>();
    private final MinecraftServer server;
    private final ContentCatalog catalog;
    private final DungeonWorldData data;
    private final TemporaryDungeonWorlds temporaryWorlds;
    private final EncounterService encounters;
    private final RewardService rewards;
    private final ProgressionService progression;
    private final RunReviewLedger reviews;
    private final CompletionHistory completionHistory;
    private final cn.saodg.platform.forge.UiSyncService ui;
    private final AdminConfigService adminConfig;
    private final cn.saodg.integration.sao.SaoProviders profiles;
    private final CompanionService companions;
    private final ProjectileService projectiles;
    private ItemReturnService itemReturns;
    private NativeExperienceService nativeExperience;
    private final Map<UUID, cn.saodg.infrastructure.persistence.NativeExperienceRecord> completionExperience = new LinkedHashMap<>();
    private final Set<UUID> completionExperienceToQueue = new LinkedHashSet<>();
    private PointsExperienceSettlement pointsExperience;
    private AuthoringService authoring;
    private final SlotAllocator allocator = new SlotAllocator();
    private final Map<UUID, RuntimeRun> runs = new LinkedHashMap<>();
    private final Map<UUID, UUID> playerRuns = new HashMap<>();
    private final Map<UUID, UUID> entityRuns = new HashMap<>();
    private final Map<Entity, UUID> insertingEnemies = new IdentityHashMap<>();
    private final Map<UUID, CompoundTag> returns = new LinkedHashMap<>();
    private final Map<UUID, Lobby> lobbies = new HashMap<>();
    private final Map<UUID, Long> lobbyExpiry = new HashMap<>();
    public record Invitation(UUID id, UUID lobby, UUID owner, long expiresAt) {}
    private final Map<UUID, Invitation> invitations = new HashMap<>();
    private final Map<UUID, Long> reconnectUntil = new HashMap<>();
    private final Map<UUID, Long> pendingRespawns = new HashMap<>();
    private long ticks;
    private boolean stopped;
    private String backgroundDifficulty = "standard";
    private boolean backgroundSelectionRestored;
    private long backgroundRetryAfter;
    private final cn.saodg.platform.forge.PreparedPlanCache preparedPlans;
    public enum TimingPhase { IDLE, ACTIVE, GENERATING, CLEANING, PLACEMENT_JOB, CLEANUP_JOB, CLEANUP_WORLD_CLOSE, CLEANUP_DISK, CHUNK_SAVE, CHECKPOINT }
    private final EnumMap<TimingPhase, cn.saodg.domain.metrics.TickWindow> timing = new EnumMap<>(TimingPhase.class);

    public TimingPhase timingPhase() {
        if (runs.values().stream().anyMatch(run -> run.record.phase == RunPhase.GENERATING)) { return TimingPhase.GENERATING; }
        if (runs.values().stream().anyMatch(run -> run.record.phase == RunPhase.CLEANING)) { return TimingPhase.CLEANING; }
        return runs.isEmpty() ? TimingPhase.IDLE : TimingPhase.ACTIVE;
    }
    public void recordTiming(TimingPhase phase, long nanos) {
        timing.computeIfAbsent(phase, ignored -> new cn.saodg.domain.metrics.TickWindow(1200)).add(Math.max(0, nanos));
    }
    public cn.saodg.domain.metrics.TickWindow.Summary timing(TimingPhase phase) {
        var window = timing.get(phase);
        return window == null ? new cn.saodg.domain.metrics.TickWindow.Summary(0, 0, 0, 0, 0, 0) : window.snapshot();
    }

    public static final class RuntimeRun {
        public final RunRecord record;
        public final Layout layout;
        public final DungeonContent.Snapshot snapshot;
        public final cn.saodg.domain.layout.BloodRoute bloodRoute;
        public StructurePlacer placer;
        public long generationStart;
        public long generationWorkTicks;
        public boolean earlyAdmitted;
        private final Set<UUID> protectedMembers = new HashSet<>();
        public CleanupJob cleanup;
        public String cleanupWait = "";
        public final Map<UUID, Long> downedSince = new HashMap<>();
        public final Map<UUID, Long> uncertainSince = new HashMap<>();
        public final Map<UUID, Long> disconnectedSince = new HashMap<>();
        public final Map<UUID, String> socialTeams = new HashMap<>();
        public net.minecraft.core.BlockPos rewardChest;
        public UUID rewardChestEntity;
        public final Map<UUID, cn.saodg.platform.forge.RewardChestScene.Placement> rewardChests = new LinkedHashMap<>();
        public cn.saodg.platform.forge.ExitPortalScene.Placement exitPortal;
        public long rewardUntil;
        public RuntimeRun(RunRecord record, Layout layout, DungeonContent.Snapshot snapshot) {
            this.record = record; this.layout = layout; this.snapshot = snapshot;
            bloodRoute = layout == null ? null : cn.saodg.domain.layout.BloodRoute.of(layout);
            if (layout != null && record.pendingKeys.keySet().stream().anyMatch(room -> room < 0 || room >= layout.rooms().size()
                    || layout.rooms().get(room).kind() != Layout.Kind.OUTPOST && (record.routePolicy != 1 || !bloodRoute.keySources().containsValue(room)))) {
                throw new IllegalArgumentException("pending key has no authored key source");
            }
            if (record.routePolicy == 1 && bloodRoute != null && record.openedRouteDoors.stream()
                    .anyMatch(door -> !bloodRoute.keySources().containsKey(door) || !record.availableKeyRooms().contains(bloodRoute.keySources().get(door)))) {
                throw new IllegalArgumentException("opened route door has no completed source room");
            }
        }
    }

    public static InstanceService find(MinecraftServer server) { return SERVICES.get(server); }
    public static InstanceService require(MinecraftServer server) {
        InstanceService service = find(server);
        if (service == null) { throw new IllegalStateException("saodg.error.not_ready"); }
        return service;
    }

    public static void start(MinecraftServer server, ContentCatalog catalog) throws IOException {
        if (SERVICES.containsKey(server)) { throw new IllegalStateException("SAODG runtime already started"); }
        InstanceService service = new InstanceService(server, catalog);
        SERVICES.put(server, service);
    }

    private InstanceService(MinecraftServer server, ContentCatalog catalog) throws IOException {
        this.server = server; this.catalog = catalog; this.data = new DungeonWorldData(server);
        this.temporaryWorlds = new TemporaryDungeonWorlds(server);
        this.preparedPlans = new cn.saodg.platform.forge.PreparedPlanCache(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/blueprints"));
        this.progression = new ProgressionService(data.state(), data::healthy);
        this.reviews = new RunReviewLedger(data.state());
        this.completionHistory = new CompletionHistory(data.state());
        this.profiles = new cn.saodg.integration.sao.SaoProviders(server);
        this.encounters = new EncounterService(server, this);
        this.companions = new CompanionService(server, this, new cn.saodg.platform.forge.CompanionPorts(List.of(
                new cn.saodg.integration.sao.SaoCompanions(server), new cn.saodg.integration.sao.SaoSpiritCompanions(server,
                () -> runs.values().stream().flatMap(run -> run.record.companions.values().stream()).toList()))));
        this.projectiles = new ProjectileService(server, this);
        var nativeRewards = new cn.saodg.platform.forge.NativeRewardTransactionPort(cn.saodg.infrastructure.persistence.PlayerSaveBarrier.nativeFiles(server));
        this.rewards = new RewardService(server, data.state(), this::checkpoint, data::healthy, () ->
                SaodgConfig.PRESET.get() == SaodgConfig.Preset.STANDALONE ? nativeRewards : cn.saodg.integration.kubejs.BridgeRegistry.wallet(server));
        this.rewards.registerFactSink(fact -> cn.saodg.integration.kubejs.BridgeRegistry.deliver(server, fact),
                () -> cn.saodg.integration.kubejs.BridgeRegistry.factsReady(server));
        this.rewards.factContext(player -> cn.saodg.integration.kubejs.BridgeRegistry.factContext(server, player));
        this.ui = new cn.saodg.platform.forge.UiSyncService(server, this);
        this.adminConfig = new AdminConfigService(server, this);
        for (Tag value : data.state().getList("slots", Tag.TAG_COMPOUND)) {
            CompoundTag slot = (CompoundTag) value;
            try {
                allocator.restore(new SlotAllocator.Lease(slot.getInt("slot"), slot.hasUUID("run") ? slot.getUUID("run") : null,
                        SlotAllocator.State.valueOf(slot.getString("state"))));
            } catch (RuntimeException error) { throw new IOException("invalid persisted slot", error); }
        }
        Set<UUID> slotOwners = new HashSet<>();
        for (var lease : allocator.snapshot().values()) {
            if (lease.runId() != null && !slotOwners.add(lease.runId())) { throw new IOException("duplicate slot owner"); }
        }
        for (Tag value : data.state().getList("returns", Tag.TAG_COMPOUND)) {
            CompoundTag entry = ((CompoundTag) value).copy();
            ReturnLocation.load(entry.getCompound("location"));
            returns.put(entry.getUUID("id"), entry);
        }
        Set<Long> recoveredDimensions = new HashSet<>();
        for (Tag value : data.state().getList("runs", Tag.TAG_COMPOUND)) {
            RunRecord record = RunRecord.load((CompoundTag) value);
            if (record.dimensionNumber > 0 && (!recoveredDimensions.add(record.dimensionNumber)
                    || record.dimensionNumber > data.state().getLong("last_dimension_number"))) {
                throw new IOException("invalid temporary dungeon ownership in journal");
            }
            if (record.phase == RunPhase.CLOSED) { continue; }
            SlotAllocator.Lease lease = allocator.snapshot().get(record.slot);
            if (!record.id.equals(lease.runId()) || lease.state() == SlotAllocator.State.FREE) {
                throw new IOException("run/slot ownership conflict; journal preserved");
            }
            // Abort unfinished encounters after restart; settled rewards remain in their own ledger.
            Saodg.LOGGER.warn("SAODG recovering unfinished run {} from phase {}; {} registered entities, {} return markers", record.id,
                    record.phase, record.managed.size(), returns.values().stream().filter(r -> r.hasUUID("run") && r.getUUID("run").equals(record.id)).count());
            if (record.phase.isCombatTimed() || record.phase == RunPhase.GENERATING || record.phase == RunPhase.READY) {
                archiveReview(new RuntimeRun(record, null, null), cn.saodg.domain.run.RunReview.Outcome.ABORTED, "server_restart");
            }
            if (record.phase != RunPhase.CLEANING) { record.phase = RunPhase.RETURNING; }
            if (lease.state() != SlotAllocator.State.QUARANTINED) { record.reason = "server_restart"; }
            record.revision++;
            runs.put(record.id, new RuntimeRun(record, null, null));
            record.managed.keySet().forEach(id -> entityRuns.put(id, record.id));
            companions.restorePending(runs.get(record.id));
        }
        for (RuntimeRun run : runs.values()) {
            if (run.record.dimensionNumber == 0 || run.record.dimensionDisposing) { continue; }
            try { restoreTemporaryWorld(run); }
            catch (IOException | RuntimeException error) {
                if (allocator.snapshot().get(run.record.slot).state() != SlotAllocator.State.QUARANTINED) {
                    allocator.transition(run.record.slot, run.record.id, SlotAllocator.State.QUARANTINED);
                }
                run.record.reason = "dimension_recovery_error";
                Saodg.LOGGER.error("SAODG could not reopen {}", run.record.dimensionKey().location(), error);
            }
        }
        for (SlotAllocator.Lease lease : allocator.snapshot().values()) {
            if (lease.state() != SlotAllocator.State.FREE && !runs.containsKey(lease.runId()) && lease.state() != SlotAllocator.State.QUARANTINED) {
                allocator.transition(lease.slot(), lease.runId(), SlotAllocator.State.QUARANTINED);
            }
        }
        checkpoint();
        try {
            itemReturns = new ItemReturnService(server, new cn.saodg.platform.forge.NativeItemReturnPort(
                    cn.saodg.infrastructure.persistence.PlayerSaveBarrier.singlePlayerFiles(server)), data::healthy,
                    this::canDeliverReturnedItem);
        } catch (Exception error) { Saodg.LOGGER.error("SAODG item returns unavailable; source records and physical assets preserved", error); }
        try {
            for (Tag result : data.state().getList("prototype_results", Tag.TAG_COMPOUND)) {
                indexCompletionExperience((CompoundTag) result);
            }
            if ((!completionExperience.isEmpty() || runs.values().stream().anyMatch(run -> !run.record.nativeExperienceLinks.isEmpty()))
                    && !Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/native_xp/manifest.nbt"))) {
                throw new IOException("native XP manifest missing while confirmed death links remain; source preserved");
            }
            var service = new NativeExperienceService(server, new cn.saodg.integration.sao.SaoExperiencePort(
                    cn.saodg.infrastructure.persistence.PlayerSaveBarrier.singlePlayerFiles(server)), data::healthy, this::knownNativeExperience, this::confirmedNativeExperience, this::canDeliverNativeExperience);
            for (var run : runs.values()) { for (var link : run.record.nativeExperienceLinks.entrySet()) {
                var entry = service.entry(link.getValue());
                if (entry == null || entry.state == cn.saodg.infrastructure.persistence.NativeExperienceRecord.State.CANCELLED
                        || !entry.run.equals(run.record.id) || !entry.enemy.equals(link.getKey()) || !confirmedNativeExperience(entry)) {
                    throw new IOException("native XP death link has no matching request; source preserved");
                }
            } }
            nativeExperience = service;
            queueCompletionExperience();
        } catch (Exception error) { Saodg.LOGGER.error("SAODG native XP unavailable; death links and source records preserved", error); }
        try { pointsExperience = new PointsExperienceSettlement(server, new cn.saodg.integration.sao.SaoPointsExperiencePort(), data::healthy); }
        catch (Exception error) { Saodg.LOGGER.error("SAODG attribute XP recovery unavailable; source orbs preserved", error); }
        reinspectLegacyPointsFailures();
        try { authoring = new AuthoringService(server, this, catalog, this::controlledTeleport); }
        catch (Exception error) { Saodg.LOGGER.error("SAODG authoring tools unavailable; source journal preserved", error); }
    }

    private void reinspectLegacyPointsFailures() throws IOException {
        // Older CLEANING failures were mislabeled as generation preflight. Only placed encounters
        // can be retried here; a generation collision must never authorize erasing foreign terrain.
        if (pointsExperience != null && pointsExperience.available() || cn.saodg.integration.NativeEncounterEntities.available()) {
            for (var run : runs.values()) {
                if (allocator.snapshot().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED
                        && (run.record.reason.equals("preflight_foreign_content") || run.record.reason.equals("cleanup_foreign_content")
                            && run.record.nativeEntities && run.record.managed.values().stream().anyMatch(e -> !e.equipmentHash().isEmpty()))
                        && !run.record.managed.isEmpty()) {
                    retryCleanup(new UUID(0, 0), run.record.id, "native_cleanup_compatibility_0_41_59");
                }
            }
        }
    }

    public String status() {
        return "runs=" + runs.size() + ", lobbies=" + lobbies.size() + ", pendingReturns=" + returns.size()
                + ", tickets=" + runs.values().stream().mapToInt(r -> (r.placer == null ? 0 : r.placer.ticketCount())
                        + (r.cleanup == null ? 0 : r.cleanup.ticketCount())).sum()
                + ", cleanupWait=" + runs.values().stream().filter(r -> !r.cleanupWait.isEmpty()).map(r -> r.record.id + ":" + r.cleanupWait).toList()
                + ", slots=" + allocator.snapshot() + ", journal=" + data.healthy() + ", content=" + catalog.snapshot().hash() + ", companions=" + companions.health()
                + ", nativeXp=" + (nativeExperience == null ? "UNAVAILABLE" : (nativeExperience.ownerAvailable() ? nativeExperience.owner() + ":BOUND_UNVERIFIED" : "OWNER_UNAVAILABLE") + ":journal=" + nativeExperience.healthy());
    }
    public ContentCatalog catalog() { return catalog; }
    public Collection<RuntimeRun> runs() { return List.copyOf(runs.values()); }
    public Map<Integer, SlotAllocator.Lease> slots() { return allocator.snapshot(); }
    public int pendingReturns() { return returns.size(); }
    public boolean healthy() { return data.healthy(); }
    public EncounterService encounters() { return encounters; }
    public RewardService rewards() { return rewards; }
    public SettlementService settlement() { return new SettlementService(this); }
    public ProgressionService progression() { return progression; }
    public DungeonContent.Snapshot content() { return catalog.snapshot(); }
    public cn.saodg.platform.forge.UiSyncService ui() { return ui; }
    public AdminConfigService adminConfig() { return adminConfig; }
    public boolean configurationBusy() { return !runs.isEmpty() || !lobbies.isEmpty() || authoring != null && !authoring.views().isEmpty(); }
    public cn.saodg.integration.sao.SaoProviders profiles() { return profiles; }
    public CompanionService companions() { return companions; }
    public ProjectileService projectiles() { return projectiles; }
    public ItemReturnService itemReturns() { return itemReturns; }
    public NativeExperienceService nativeExperience() { return nativeExperience; }
    public PointsExperienceSettlement pointsExperience() { return pointsExperience; }
    public boolean nativeExperienceAvailable() { return data.healthy() && nativeExperience != null && nativeExperience.healthy(); }
    private boolean knownNativeExperience(cn.saodg.infrastructure.persistence.NativeExperienceRecord entry) {
        var run = runs.get(entry.run); if (run == null) { return false; } var enemy = run.record.managed.get(entry.enemy);
        return enemy != null && enemy.encounterId().equals(entry.encounter) && enemy.entityType().equals(entry.type) && run.record.members.contains(entry.player);
    }
    private boolean confirmedNativeExperience(cn.saodg.infrastructure.persistence.NativeExperienceRecord entry) {
        if (cn.saodg.domain.reward.CompletionExperience.TYPE.equals(entry.type)) {
            var certified = completionExperience.get(entry.id);
            return certified != null && certified.fingerprint.equals(entry.fingerprint) && certified.commit.equals(entry.commit);
        }
        var run = runs.get(entry.run); if (run == null) { return false; }
        var enemy = run.record.managed.get(entry.enemy);
        return enemy != null && run.record.confirmedEnemyDeaths.contains(entry.enemy) && entry.id.equals(run.record.nativeExperienceLinks.get(entry.enemy))
                && enemy.encounterId().equals(entry.encounter) && enemy.entityType().equals(entry.type) && run.record.members.contains(entry.player);
    }
    public boolean itemReturnsAvailable() { return data.healthy() && itemReturns != null && itemReturns.healthy(); }
    private boolean canDeliverReturnedItem(UUID player) {
        var downed = profiles.downed(player);
        return !pendingRespawns.containsKey(player) && downed.known() && !downed.value()
                && !rewards.hasActiveTransaction(player);
    }
    private boolean canDeliverNativeExperience(UUID run, UUID player) {
        var current = runForPlayer(player);
        return canDeliverReturnedItem(player) && (current == null || current.record.id.equals(run));
    }
    private int nativeExperienceBudget(Layout layout, DungeonContent.Snapshot snapshot, cn.saodg.domain.encounter.EncounterTuning tuning) {
        int waves = layout.rooms().stream().map(room -> snapshot.rooms().get(room.definitionId()).encounter())
                .filter(id -> !id.isEmpty()).mapToInt(id -> snapshot.encounters().get(id).waves().size()).sum();
        int count = 4; // Reserve one certified completion request per possible party member as well as kills.
        for (var room : layout.rooms()) {
            var definition = snapshot.rooms().get(room.definitionId());
            if (room.kind() == Layout.Kind.BOSS) { count += 1 + snapshot.bosses().get(definition.boss()).guardCount(); }
            else if (room.kind() == Layout.Kind.COMBAT || room.kind() == Layout.Kind.ELITE || room.kind() == Layout.Kind.OUTPOST) {
                count += snapshot.encounters().get(definition.encounter()).waves().stream().mapToInt(wave -> tuning.population(wave.count(), definition.shape().cells().size(), wave.starredCount(), waves)).sum();
            }
        }
        if (count < 0 || count > 512) { throw new IllegalStateException("saodg.native_xp.capacity"); } return count;
    }
    public AuthoringService authoring() {
        if (authoring == null) { throw new IllegalStateException("saodg.authoring.not_ready"); } return authoring;
    }
    public boolean canAct(UUID player) {
        var online = server.getPlayerList().getPlayer(player);
        if (online == null || !online.isAlive() || online.isSpectator() || cn.saodg.platform.forge.AssetGuard.frozen(online)) { return false; }
        var run = runForPlayer(player); if (run != null && (run.record.eliminated.contains(player) || run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY)) { return false; }
        var downed = profiles.downed(player); return downed.known() && !downed.value();
    }
    public boolean isDowned(UUID player) { var downed = profiles.downed(player); return downed.known() && downed.value(); }
    public ListTag resultSummaries(UUID player, int limit) {
        if (limit < 0 || limit > 100) { throw new IllegalArgumentException("invalid history page bound"); }
        ListTag result = new ListTag();
        for (var entry : completionHistory.recent(player, limit)) {
            var record = entry.result();
            var member = entry.member();
            CompoundTag summary = new CompoundTag(); summary.putUUID("id", record.getUUID("id"));
            summary.putString("outcome", "COMPLETED"); summary.putLong("history_sequence", record.contains("history_sequence", Tag.TAG_LONG) ? record.getLong("history_sequence") : -1);
            for (String key : new String[] {"score", "combat_score", "exploration_score", "time_score", "teamwork_score", "deaths"}) { summary.putInt(key, record.getInt(key)); }
            summary.putLong("elapsed", record.getLong("elapsed")); summary.putString("grade", record.getString("grade"));
            summary.putString("reward_status", record.getString("reward_status"));
            summary.putString("dungeon", record.getString("dungeon")); summary.putString("difficulty", record.getString("difficulty"));
            summary.putBoolean("clear_certified", record.getInt("progression_schema") == 1 && member.getBoolean("progression_eligible"));
            summary.put("participation", participation(member.getLong("present"), member.getInt("actions"), record.getLong("elapsed"), record.getInt("participation_version"), true));
            result.add(summary);
        }
        for (var review : reviews.recent(player, limit)) {
            var summary = new CompoundTag(); summary.putUUID("id", review.id()); summary.putString("outcome", review.outcome().name()); summary.putLong("history_sequence", review.sequence());
            summary.putString("reason_key", reviewReason(review.reason())); summary.putString("dungeon", review.dungeon()); summary.putString("difficulty", review.difficulty());
            summary.putLong("elapsed", review.elapsed()); summary.putInt("deaths", review.deaths()); summary.putString("reward_status", "NO_SUCCESS_REWARDS"); summary.putBoolean("clear_certified", false);
            var member = review.members().get(player); var evidence = participation(member.present(), member.actions(), review.elapsed(), review.participationVersion(), true);
            evidence.putBoolean("eligible", false); evidence.putString("reason", "no_completion"); summary.put("participation", evidence);
            var progress = review.progress(); var details = new CompoundTag(); details.putBoolean("known", progress.known());
            details.putInt("combat", progress.combat()); details.putInt("combat_total", progress.combatTotal()); details.putInt("puzzles", progress.puzzles()); details.putInt("puzzle_total", progress.puzzleTotal());
            details.putInt("secrets", progress.secrets()); details.putInt("secret_total", progress.secretTotal()); details.putInt("discovered", progress.discovered()); details.putInt("rooms", progress.rooms()); summary.put("progress", details);
            result.add(summary);
        }
        var sorted = result.stream().map(value -> (CompoundTag) value).sorted(Comparator.comparingLong((CompoundTag value) -> value.getLong("history_sequence")).reversed()).limit(limit).toList();
        var page = new ListTag(); sorted.forEach(page::add); return page;
    }
    public static String reviewReason(String reason) {
        return "saodg.review.reason." + switch (reason) {
            case "hard_timeout" -> "timeout"; case "party_defeated" -> "defeated"; case "all_left" -> "withdrawn";
            case "server_restart", "server_stopping" -> "restart"; case "reconnect_window_expired" -> "disconnected";
            case "generation_timeout" -> "generation";
            default -> reason.startsWith("admin:") ? "admin" : "system";
        };
    }
    private void archiveReview(RuntimeRun run, cn.saodg.domain.run.RunReview.Outcome outcome, String reason) throws IOException {
        if (run.record.background) { return; }
        if (reviews.contains(run.record.id) || completionHistory.contains(run.record.id)) { return; }
        var progress = cn.saodg.domain.run.RunReview.Progress.unknown();
        if (run.layout != null && run.snapshot != null) {
            int combat = 0, combatTotal = 0, puzzles = 0, puzzleTotal = 0, secretTotal = 0;
            for (var room : run.layout.rooms()) {
                if (Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.OUTPOST).contains(room.kind())) { combatTotal++; if (run.record.completed.contains(room.index())) { combat++; } }
                if (room.kind() == Layout.Kind.PUZZLE) { puzzleTotal++; if (run.record.completed.contains(room.index()) && !run.record.failedPuzzles.contains(room.index())) { puzzles++; } }
                secretTotal += run.snapshot.rooms().get(room.definitionId()).secrets().size();
            }
            progress = new cn.saodg.domain.run.RunReview.Progress(true, combat, combatTotal, puzzles, puzzleTotal, run.record.secrets.size(), secretTotal, run.record.discovered.size(), run.layout.rooms().size());
        }
        Map<UUID, cn.saodg.domain.run.RunReview.Member> members = new LinkedHashMap<>();
        for (UUID member : run.record.members) { members.put(member, new cn.saodg.domain.run.RunReview.Member(run.record.present.getOrDefault(member, 0L), run.record.actions.getOrDefault(member, 0))); }
        reviews.stage(new cn.saodg.domain.run.RunReview(run.record.id, run.record.dungeonId, run.record.difficulty, outcome, run.record.phase, reason.substring(0, Math.min(512, reason.length())),
                run.record.elapsed, run.record.deaths, Math.incrementExact(data.state().getLong("revision")), progress, run.record.participationVersion, members));
    }
    public CompoundTag participation(UUID player) {
        var run = runForPlayer(player); if (run == null) { return new CompoundTag(); }
        return participation(run.record.present.getOrDefault(player, 0L), run.record.actions.getOrDefault(player, 0), run.record.elapsed, run.record.participationVersion, false);
    }
    private static CompoundTag participation(long present, int actions, long elapsed, int version, boolean finished) {
        CompoundTag tag = new CompoundTag(); long required = cn.saodg.domain.score.Score.requiredPresence(elapsed);
        boolean eligible = version == 2 && cn.saodg.domain.score.Score.eligible(present, elapsed, actions);
        tag.putLong("present", present); tag.putLong("required", required); tag.putInt("actions", actions); tag.putBoolean("eligible", eligible); tag.putBoolean("final", finished);
        tag.putString("reason", version != 2 ? "legacy" : present < required ? "presence_short" : actions <= 0 ? "no_action" : "eligible"); return tag;
    }
    public RuntimeRun run(UUID id) { return runs.get(id); }
    public ServerLevel level(RuntimeRun run) {
        if (run == null) { return null; }
        return run.record.dimensionNumber == 0 ? server.getLevel(InstanceServiceDimension.KEY) : temporaryWorlds.get(run.record);
    }
    public boolean inWorld(RuntimeRun run, Entity entity) {
        var world = level(run);
        return world != null && entity != null && entity.level() == world;
    }
    public RuntimeRun runForPlayer(UUID player) { return runs.get(playerRuns.get(player)); }

    public void watch(ServerPlayer observer, ServerPlayer target) throws IOException {
        assertThread();
        requireOnlineActor(observer);
        RuntimeRun run = runForPlayer(target.getUUID());
        if (!SaodgConfig.ADMIN_WATCH_ENABLED.get() || !data.healthy() || observer == target || !observer.isAlive() || observer.isPassenger()
                || observer.isVehicle() || observer.isSleeping() || runForPlayer(observer.getUUID()) != null
                || !target.isAlive() || !inWorld(run, target) || !(run.record.phase.isCombatTimed()
                || run.record.phase == RunPhase.SETTLING || run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY)) {
            throw new IllegalStateException("saodg.admin.watch.unavailable");
        }
        CompoundTag existing = returns.get(observer.getUUID());
        if (existing != null && existing.getBoolean("watch")) { unwatch(observer); }
        if (returns.containsKey(observer.getUUID()) || InstanceServiceDimension.isDungeon(observer.level().dimension())
                || cn.saodg.platform.forge.AssetGuard.frozen(observer) || cn.saodg.platform.forge.AssetGuard.writing(observer)) {
            throw new IllegalStateException("saodg.admin.watch.unavailable");
        }
        CompoundTag marker = new CompoundTag();
        marker.putUUID("id", observer.getUUID());
        marker.putUUID("run", run.record.id);
        marker.putBoolean("watch", true);
        marker.put("location", ReturnLocation.capture(observer).save());
        returns.put(observer.getUUID(), marker);
        checkpoint();
        observer.setGameMode(GameType.SPECTATOR);
        var world = level(run);
        controlledTeleport(observer, world, target.getX(), target.getY() + 1, target.getZ(), target.getYRot(), target.getXRot());
        if (observer.level() != world) {
            returnPlayer(observer);
            throw new IOException("watch teleport rejected");
        }
        observer.sendSystemMessage(Component.translatable("saodg.admin.watch.started", target.getGameProfile().getName(),
                run.record.dimensionKey().location().toString()));
    }

    public void unwatch(ServerPlayer observer) throws IOException {
        assertThread();
        CompoundTag marker = returns.get(observer.getUUID());
        if (marker == null || !marker.getBoolean("watch")) { throw new IllegalStateException("saodg.admin.watch.inactive"); }
        returnPlayer(observer);
    }

    private void returnWatchers(RuntimeRun run) throws IOException {
        for (var entry : List.copyOf(returns.entrySet())) {
            if (!entry.getValue().getBoolean("watch") || !pendingReturn(run, entry.getKey())) { continue; }
            ServerPlayer observer = server.getPlayerList().getPlayer(entry.getKey());
            if (observer != null && observer.isAlive() && !observer.hasDisconnected()) { returnPlayer(observer); }
        }
    }
    /** Frozen rosters are historical facts, not permission to notify a returned or readmitted player. */
    public void notifyRun(RuntimeRun run, String key, Object... args) {
        assertThread();
        if (runs.get(run.record.id) != run) { return; }
        var notice = new cn.saodg.platform.forge.network.DungeonNotice(run.record.id, Component.translatable(key, args));
        for (UUID id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null && !player.hasDisconnected() && runForPlayer(id) == run) {
                if (cn.saodg.platform.forge.SaodgNetwork.remotePresent(player)) { cn.saodg.platform.forge.SaodgNetwork.send(player, notice); }
                else { player.sendSystemMessage(notice.message()); }
            }
        }
    }
    /** UI access only. A returned, confirmed casualty never regains gameplay membership through this lookup. */
    public RuntimeRun viewingRunForPlayer(UUID player) {
        RuntimeRun active = runForPlayer(player);
        if (active != null) { return active; }
        if (lobbyFor(player) != null) { return null; }
        RuntimeRun watching = null;
        for (RuntimeRun run : runs.values()) {
            if (run.layout != null && (run.record.phase.isCombatTimed() || run.record.phase == RunPhase.SETTLING)
                    && run.record.members.contains(player) && run.record.eliminated.contains(player)
                    && run.record.confirmedPlayerDeaths.contains(player)) { watching = run; }
        }
        return watching;
    }
    public List<CompoundTag> prototypeResults() {
        return data.state().getList("prototype_results", Tag.TAG_COMPOUND).stream().map(value -> ((CompoundTag) value).copy()).toList();
    }

    public boolean isRegisteredEnemy(RuntimeRun run, Entity entity) {
        var registration = run.record.managed.get(entity.getUUID());
        boolean supported = entity instanceof cn.saodg.platform.forge.entity.DungeonEnemy
                || cn.saodg.platform.forge.RoomEnemyTypes.matchesSupport(entity)
                || run.record.nativeEntities && cn.saodg.integration.NativeEncounterEntities.matches(entity)
                || run.record.vanillaEnemies && cn.saodg.platform.forge.RoomEnemyTypes.matchesVanilla(entity);
        return supported && registration != null && inWorld(run, entity)
                && entity.level() instanceof ServerLevel actualWorld && actualWorld.getEntity(entity.getUUID()) == entity
                && registration.entityType().equals(Objects.requireNonNull(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())).toString());
    }
    public void registerEnemy(RuntimeRun run, RunRecord.ManagedEntity registration) {
        assertThread();
        if (runs.get(run.record.id) != run || !run.record.phase.isCombatTimed() || run.record.managed.size() >= 512
                || cn.saodg.domain.encounter.NativeEncounterIds.approved(registration.entityType()) && !run.record.nativeEntities
                || cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(registration.entityType()) && !run.record.vanillaEnemies
                || entityRuns.containsKey(registration.id()) || run.record.members.contains(registration.id())) {
            throw new IllegalStateException("invalid managed entity registration");
        }
        run.record.managed.put(registration.id(), registration); entityRuns.put(registration.id(), run.record.id);
    }
    /** Legacy scaling suppression only; insertion never grants run or combat authority. */
    public boolean isInsertingEnemy(Entity entity) {
        if (entity == null || !server.isSameThread() || entity.isRemoved()) { return false; }
        UUID id = insertingEnemies.get(entity);
        return id != null && inWorld(runs.get(id), entity);
    }
    public boolean addRegisteredEnemy(RuntimeRun run, Entity entity) {
        assertThread();
        var registration = run.record.managed.get(entity.getUUID());
        var world = level(run);
        boolean supported = entity instanceof cn.saodg.platform.forge.entity.DungeonEnemy
                || cn.saodg.platform.forge.RoomEnemyTypes.matchesSupport(entity)
                || run.record.nativeEntities && cn.saodg.integration.NativeEncounterEntities.matches(entity)
                || run.record.vanillaEnemies && cn.saodg.platform.forge.RoomEnemyTypes.matchesVanilla(entity);
        if (runs.get(run.record.id) != run || !run.record.phase.isCombatTimed() || !supported || entity.isRemoved()
                || entity.level() != world || world.getEntity(entity.getUUID()) != null || registration == null
                || !run.record.id.equals(entityRuns.get(entity.getUUID())) || insertingEnemies.containsKey(entity)
                || !registration.entityType().equals(String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())))) {
            throw new IllegalStateException("invalid registered enemy insertion");
        }
        insertingEnemies.put(entity, run.record.id);
        try { return world.addFreshEntity(entity); }
        finally { insertingEnemies.remove(entity); }
    }
    public void teleportToRoom(RuntimeRun run, ServerPlayer player, int room) throws IOException {
        assertThread();
        if (!run.record.members.contains(player.getUUID()) || run.record.eliminated.contains(player.getUUID()) || run.layout == null) {
            throw new IOException("invalid room teleport membership");
        }
        var placed = run.layout.rooms().get(room); var definition = run.snapshot.rooms().get(placed.definitionId());
        BlockPos pos = StructurePlacer.world(run.record.slot, placed, definition, definition.arrival());
        if (!ReturnLocation.safe(level(run), pos.getX() + .5, pos.getY(), pos.getZ() + .5)) { throw new IOException("room landing unsafe"); }
        float yaw = 0;
        if (room == 0) {
            var link = run.layout.links().stream().filter(candidate -> candidate.a() == 0 || candidate.b() == 0).findFirst().orElseThrow();
            var facing = Layout.port(placed, link.a() == 0 ? link.portA() : link.portB()).facing();
            yaw = (float) (Math.toDegrees(Math.atan2(facing.dz, facing.dx)) - 90);
        }
        controlledTeleport(player, level(run), pos.getX() + .5, pos.getY(), pos.getZ() + .5, yaw, 0);
        companions.followTeleport(run, player, room);
    }

    /** Production boss-completion handler: archives scores, prepares personal offers when enabled, and enters SETTLING. */
    public void completePrototype(RuntimeRun run, cn.saodg.domain.score.Score score) throws IOException {
        assertThread();
        if (run == null || runs.get(run.record.id) != run || run.record.phase != RunPhase.BOSS_ACTIVE) { return; }
        ListTag results = data.state().getList("prototype_results", Tag.TAG_COMPOUND);
        if (data.state().contains("prototype_results") && !data.state().contains("prototype_results", Tag.TAG_LIST)) { throw new IOException("corrupt prototype result ledger"); }
        boolean exists = completionHistory.contains(run.record.id);
        ProgressionService.Completion certified = null;
        CompoundTag completionResult = null;
        if (!exists) {
            CompoundTag result = run.record.save();
            result.putLong("history_sequence", Math.incrementExact(data.state().getLong("revision")));
            result.remove("projectiles"); result.putInt("projectile_count", run.record.projectiles.size());
            result.putString("result_type", "prototype_completed"); result.putString("reward_status", run.record.rewardsEnabled ? "OFFERS_PREPARED" : "NOT_IMPLEMENTED");
            result.putInt("score", score.total()); result.putString("grade", score.grade());
            result.putInt("combat_score", score.combat()); result.putInt("exploration_score", score.exploration());
            result.putInt("time_score", score.time()); result.putInt("teamwork_score", score.teamwork());
            certified = ProgressionService.certify(result);
            if (run.record.rewardsEnabled && run.record.nativeExperienceReserved > 0) {
                if (!nativeExperienceAvailable() || !nativeExperience.ownerAvailable()) { throw new IOException("completion XP owner unavailable"); }
                CompletionExperiencePlan.stamp(result, nativeExperience.owner());
            }
            if (run.record.rewardsEnabled) {
                Map<UUID, RewardService.Evidence> evidence = new LinkedHashMap<>();
                for (UUID member : run.record.members) {
                    evidence.put(member, new RewardService.Evidence(run.record.present.getOrDefault(member, 0L), run.record.actions.getOrDefault(member, 0)));
                }
                var definition = run.snapshot.dungeons().get(run.record.dungeonId);
                try {
                    rewards.prepareCompletionForPort(new RewardService.Completion(run.record.id, run.record.dungeonId, run.record.difficulty,
                            run.record.contentHash, score.total(), run.record.elapsed, evidence, run.record.circuitBonuses.size(), run.record.mathBonuses(), run.record.rewardTuning, run.record.eventExperience()), run.snapshot.rewards().get(run.record.rewardProfile.isEmpty() ? definition.rewardProfile() : run.record.rewardProfile), run.record.rewardPort, false);
                } catch (Exception error) { throw new IOException("reward plan preparation failed", error); }
            }
            results.add(result);
            completionResult = result;
            data.state().put("prototype_results", results);
            completionHistory.index(result);
        }
        run.record.phase = RunPhase.SETTLING; run.record.revision++; checkpoint();
        if (certified != null) { progression.index(certified); }
        if (completionResult != null) {
            indexCompletionExperience(completionResult);
            queueCompletionExperience();
        }
        notifyRun(run, run.record.rewardsEnabled ? "saodg.run.rewards_prepared" : "saodg.run.prototype_completed", score.total(), score.grade());
        settlement().begin(run, server);
        cn.saodg.platform.forge.DungeonSounds.party(server, run, cn.saodg.platform.forge.DungeonSounds.Cue.VICTORY);
    }

    private void indexCompletionExperience(CompoundTag result) throws IOException {
        for (var request : CompletionExperiencePlan.read(result)) {
            var previous = completionExperience.putIfAbsent(request.id, request);
            if (previous != null && !previous.fingerprint.equals(request.fingerprint)) { throw new IOException("conflicting completion XP certificate"); }
            completionExperienceToQueue.add(request.id);
        }
    }

    private void queueCompletionExperience() {
        if (nativeExperience == null || !nativeExperience.healthy() || !data.healthy()) { return; }
        for (var iterator = completionExperienceToQueue.iterator(); iterator.hasNext();) {
            var request = completionExperience.get(iterator.next());
            try { nativeExperience.enqueueCompletion(request); iterator.remove(); }
            catch (IOException error) {
                Saodg.LOGGER.error("SAODG certified completion XP remains pending: {}", request.id, error);
                return;
            }
        }
    }

    public UUID ownerOf(Entity entity) {
        if (entity == null) { return null; }
        if (entity instanceof cn.saodg.platform.forge.entity.DungeonMathNpc npc) { return encounters.math().owns(npc) ? npc.runId() : null; }
        if (entity instanceof ServerPlayer player && server.getPlayerList().getPlayer(player.getUUID()) != player) { return null; }
        if (entity instanceof net.minecraft.world.entity.projectile.Projectile) { return projectiles.runId(entity); }
        if (!InstanceServiceDimension.isDungeon(entity.level().dimension())) { return entity instanceof ServerPlayer ? null : companions.runId(entity); }
        UUID id = entity instanceof ServerPlayer ? playerRuns.get(entity.getUUID()) : entityRuns.get(entity.getUUID());
        RuntimeRun run = runs.get(id);
        if (!inWorld(run, entity) || run.record.phase == RunPhase.CLOSED) { return entity instanceof ServerPlayer ? null : companions.runId(entity); }
        if (entity instanceof ServerPlayer && run.record.eliminated.contains(entity.getUUID())) { return null; }
        if (!(entity instanceof ServerPlayer) && !isRegisteredEnemy(run, entity)) { return companions.runId(entity); }
        return id;
    }
    public UUID contributingPlayer(Entity entity) {
        if (entity == null) { return null; }
        if (entity instanceof ServerPlayer player) { return ownerOf(player) == null ? null : player.getUUID(); }
        if (entity instanceof net.minecraft.world.entity.projectile.Projectile) { return projectiles.playerOwner(entity); }
        return companions.playerOwner(entity);
    }
    public boolean effectAllowed(Entity source) {
        if (source instanceof net.minecraft.world.entity.projectile.Projectile) { return projectiles.runId(source) != null; }
        UUID actor = contributingPlayer(source); return actor == null ? ownerOf(source) != null : canAct(actor);
    }

    public Lobby lobbyFor(UUID player) {
        return lobbies.values().stream().filter(l -> l.members().contains(player)).findFirst().orElse(null);
    }

    public Lobby createLobby(ServerPlayer owner, String difficulty) {
        assertThread();
        requireOnlineActor(owner);
        if (lobbyFor(owner.getUUID()) != null || returns.containsKey(owner.getUUID()) || playerRuns.containsKey(owner.getUUID())) {
            throw new IllegalStateException("saodg.error.busy");
        }
        var definition = catalog.snapshot().dungeons().get("saodg:ruins_01");
        if (definition == null || !definition.sequences().containsKey(difficulty)) { throw new IllegalArgumentException("saodg.error.content"); }
        Lobby lobby = Lobby.create(UUID.randomUUID(), owner.getUUID(), new Lobby.Selection(definition.id(), difficulty, catalog.snapshot().hash()));
        lobbies.put(lobby.id(), lobby); lobbyExpiry.put(lobby.id(), ticks + SaodgConfig.LOBBY_TIMEOUT_TICKS.get());
        invitations.remove(owner.getUUID());
        return lobby;
    }

    public Lobby invite(ServerPlayer owner, ServerPlayer member) {
        assertThread();
        requireOnlineActor(owner); requireOnlineActor(member);
        Lobby lobby = requireLobby(owner.getUUID());
        if (!lobby.owner().equals(owner.getUUID())) { throw new SecurityException("saodg.error.owner"); }
        if (lobbyFor(member.getUUID()) != null || playerRuns.containsKey(member.getUUID()) || returns.containsKey(member.getUUID())
                || lobby.members().size() >= SaodgConfig.MAX_PLAYERS.get()) { throw new IllegalStateException("saodg.error.busy"); }
        Invitation existing = invitationFor(member.getUUID());
        if (existing != null && !existing.lobby().equals(lobby.id())) { throw new IllegalStateException("saodg.party.invitation_pending"); }
        Invitation invitation = existing != null ? existing : new Invitation(UUID.randomUUID(), lobby.id(), owner.getUUID(), ticks + 2400);
        invitations.put(member.getUUID(), invitation);
        if (existing == null) { lobbyActivity(lobby); }
        member.sendSystemMessage(Component.translatable("saodg.party.received", owner.getDisplayName())
                .append(Component.translatable("saodg.party.accept_chat").withStyle(style -> style.withColor(net.minecraft.ChatFormatting.GREEN)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/saodg accept " + invitation.id()))))
                .append(Component.translatable("saodg.party.decline_chat").withStyle(style -> style.withColor(net.minecraft.ChatFormatting.RED)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/saodg decline " + invitation.id())))));
        owner.sendSystemMessage(Component.translatable("saodg.party.sent", member.getDisplayName()));
        return lobby;
    }

    public Invitation invitationFor(UUID player) {
        Invitation invitation = invitations.get(player);
        if (invitation == null) { return null; }
        Lobby lobby = lobbies.get(invitation.lobby());
        return invitation.expiresAt() > ticks && lobby != null && lobbyExpiry.getOrDefault(lobby.id(), 0L) > ticks
                && lobby.owner().equals(invitation.owner()) ? invitation : null;
    }

    public Lobby joinLobby(ServerPlayer member, UUID owner) {
        Invitation invitation = invitationFor(member.getUUID());
        if (invitation == null || !invitation.owner().equals(owner)) { throw new IllegalStateException("saodg.party.invitation_invalid"); }
        return acceptInvitation(member, invitation.id());
    }

    public Lobby acceptInvitation(ServerPlayer member, UUID token) {
        assertThread(); requireOnlineActor(member);
        Invitation invitation = invitationFor(member.getUUID());
        if (invitation == null || !invitation.id().equals(token)) { throw new IllegalStateException("saodg.party.invitation_invalid"); }
        Lobby lobby = lobbies.get(invitation.lobby());
        if (server.getPlayerList().getPlayer(lobby.owner()) == null || lobbyFor(member.getUUID()) != null
                || playerRuns.containsKey(member.getUUID()) || returns.containsKey(member.getUUID())
                || lobby.members().size() >= SaodgConfig.MAX_PLAYERS.get()) { throw new IllegalStateException("saodg.error.busy"); }
        List<UUID> next = new ArrayList<>(lobby.members()); next.add(member.getUUID());
        Lobby changed = lobby.configure(lobby.owner(), lobby.revision(), lobby.selection(), next);
        lobbies.put(changed.id(), changed); invitations.remove(member.getUUID()); lobbyActivity(changed);
        broadcast(changed.members(), "saodg.lobby.invited", member.getDisplayName(), changed.revision());
        return changed;
    }

    public void declineInvitation(ServerPlayer member, UUID token) {
        assertThread(); requireOnlineActor(member);
        Invitation invitation = invitationFor(member.getUUID());
        if (invitation == null || !invitation.id().equals(token)) { throw new IllegalStateException("saodg.party.invitation_invalid"); }
        invitations.remove(member.getUUID());
        member.sendSystemMessage(Component.translatable("saodg.party.declined"));
    }

    private void requireOnlineActor(ServerPlayer player) {
        if (player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player) { throw new SecurityException("saodg.error.busy"); }
    }

    public Lobby removeLobbyMember(ServerPlayer owner, UUID member, long expectedRevision) {
        assertThread();
        if (owner.server != server || server.getPlayerList().getPlayer(owner.getUUID()) != owner) { throw new SecurityException("saodg.error.owner"); }
        Lobby lobby = requireLobby(owner.getUUID());
        if (!lobby.owner().equals(owner.getUUID())) { throw new SecurityException("saodg.error.owner"); }
        if (lobby.revision() != expectedRevision) { throw new IllegalStateException("saodg.ui.stale_context"); }
        if (owner.getUUID().equals(member)) { throw new IllegalStateException("saodg.lobby.remove_owner"); }
        if (!lobby.members().contains(member)) { throw new IllegalStateException("saodg.lobby.member_missing"); }
        List<UUID> members = new ArrayList<>(lobby.members()); members.remove(member);
        Lobby changed = lobby.configure(owner.getUUID(), expectedRevision, lobby.selection(), members);
        lobbies.put(changed.id(), changed);
        lobbyActivity(changed);
        broadcast(changed.members(), "saodg.lobby.changed", changed.revision());
        var removed = server.getPlayerList().getPlayer(member);
        if (removed != null) { removed.sendSystemMessage(Component.translatable("saodg.lobby.removed")); }
        return changed;
    }

    public Lobby configure(ServerPlayer actor, String difficulty) {
        assertThread(); requireOnlineActor(actor);
        Lobby lobby = requireLobby(actor.getUUID());
        var definition = catalog.snapshot().dungeons().get(lobby.selection().dungeonId());
        if (definition == null || !definition.sequences().containsKey(difficulty)) { throw new IllegalArgumentException("saodg.error.content"); }
        Lobby next = lobby.configure(actor.getUUID(), lobby.revision(), new Lobby.Selection(definition.id(), difficulty, catalog.snapshot().hash()), lobby.members());
        if (next != lobby) {
            lobbies.put(next.id(), next); lobbyActivity(next); broadcast(next.members(), "saodg.lobby.changed", next.revision());
        }
        return next;
    }

    public void confirm(ServerPlayer actor, long revision) {
        confirm(actor, revision, false);
    }
    public void unconfirm(ServerPlayer actor, long revision) {
        assertThread(); requireOnlineActor(actor);
        Lobby lobby = requireLobby(actor.getUUID());
        if (lobby.revision() != revision) { throw new IllegalStateException("saodg.ui.stale_context"); }
        Lobby changed = lobby.unconfirm(actor.getUUID(), revision);
        deathRiskConfirmations.remove(actor.getUUID());
        if (changed == lobby) { return; }
        lobbies.put(lobby.id(), changed);
        lobbyActivity(changed);
        broadcast(lobby.members(), "saodg.lobby.unready", actor.getDisplayName(), changed.ready().size(), changed.members().size());
    }
    private final Map<UUID, String> deathRiskConfirmations = new HashMap<>();
    public boolean deathRisk(ServerPlayer player) {
        return !player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                || !dimension().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
    }
    private String deathRiskContext(ServerPlayer player, Lobby lobby) {
        return lobby.id() + ":" + lobby.revision() + ":" + lobby.selection() + ":" + lobby.members() + ":"
                + player.level().dimension().location() + ":" + player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                + ":" + dimension().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
    }
    public boolean deathRiskConfirmed(ServerPlayer player, Lobby lobby) {
        return deathRiskContext(player, lobby).equals(deathRiskConfirmations.get(player.getUUID()));
    }
    public void confirm(ServerPlayer actor, long revision, boolean acceptDeathRisk) {
        assertThread(); requireOnlineActor(actor);
        Lobby lobby = requireLobby(actor.getUUID());
        if (lobby.revision() != revision) { throw new IllegalStateException("saodg.ui.stale_context"); }
        if (deathRisk(actor) && !acceptDeathRisk) { throw new IllegalStateException("saodg.ui.death_risk_required"); }
        if (!lobby.selection().contentVersion().equals(catalog.snapshot().hash())) { throw new IllegalStateException("saodg.error.content_changed"); }
        requireProgressionMembers(actor, List.of(actor.getUUID()), catalog.snapshot().dungeons().get(lobby.selection().dungeonId()), lobby.selection().difficulty());
        Lobby confirmed = lobby.confirm(actor.getUUID(), revision);
        boolean changed = !confirmed.equals(lobby) || !deathRiskConfirmed(actor, lobby);
        lobbies.put(lobby.id(), confirmed);
        deathRiskConfirmations.put(actor.getUUID(), deathRiskContext(actor, confirmed));
        if (changed) {
            lobbyActivity(confirmed);
            broadcast(lobby.members(), "saodg.lobby.ready", actor.getDisplayName(), confirmed.ready().size(), confirmed.members().size(), confirmed.revision());
        }
    }

    private void requireEntryMembers(List<UUID> members) {
        for (UUID member : members) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player == null || !player.isAlive() || player.hasDisconnected() || player.isPassenger() || player.isSleeping()
                    || player.isSpectator() || playerRuns.containsKey(member) || returns.containsKey(member) || pendingRespawns.containsKey(member)
                    || cn.saodg.platform.forge.AssetGuard.frozen(player) || cn.saodg.platform.forge.AssetGuard.writing(player)
                    || InstanceServiceDimension.isDungeon(player.level().dimension())) { throw new IllegalStateException("saodg.error.busy"); }
            // Entry with drops enabled requires both personal consent (below) and a live defeat guard.
            if (deathRisk(player) && !cn.saodg.platform.forge.InstanceEvents.defeatGuardReady()) {
                throw new IllegalStateException("saodg.error.death_assets");
            }
            if (profiles.detected()) {
                String readiness = nativeExperience == null ? "saodg.native_xp.owner_unavailable" : nativeExperience.readiness(player);
                if (!readiness.isEmpty()) { throw new IllegalStateException(readiness); }
            }
            var downed = profiles.downed(member);
            if (!downed.known() || downed.value()) { throw new IllegalStateException("saodg.integration.member_unavailable"); }
            if (deathRisk(player) && !deathRiskConfirmed(player, requireLobby(member))) {
                throw new IllegalStateException("saodg.ui.death_risk_required");
            }
        }
    }

    private void requireProgressionMembers(ServerPlayer requester, List<UUID> members, DungeonContent.Definition definition, String difficulty) {
        if (definition == null) { throw new IllegalStateException("saodg.error.content"); }
        for (UUID member : members) {
            var player = server.getPlayerList().getPlayer(member);
            String reason = player == null ? "saodg.integration.member_unavailable" : progression.rejection(player, definition, difficulty);
            if (!reason.isEmpty()) {
                requester.sendSystemMessage(Component.translatable("saodg.progression.member_blocked", player == null ? member.toString() : player.getGameProfile().getName(), Component.translatable(reason)));
                throw new IllegalStateException("saodg.progression.team_locked");
            }
        }
    }

    public long lobbyRemaining(UUID id) { return Math.max(0, lobbyExpiry.getOrDefault(id, ticks) - ticks); }
    private void lobbyActivity(Lobby lobby) {
        // Never resurrect a deadline that has already elapsed, including a late leave operation.
        if (lobbyExpiry.getOrDefault(lobby.id(), 0L) > ticks) {
            lobbyExpiry.put(lobby.id(), ticks + SaodgConfig.LOBBY_TIMEOUT_TICKS.get());
        }
    }
    private void expireLobby(Lobby lobby) {
        lobbies.remove(lobby.id()); lobbyExpiry.remove(lobby.id());
        lobby.members().forEach(deathRiskConfirmations::remove);
        broadcast(lobby.members(), "saodg.lobby.expired");
    }

    /** Shared server-owned environment rejection for both the menu and the actual start command. */
    public String startEnvironmentBlocker() {
        assertThread();
        if (server.getWorldData().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) { return "saodg.error.peaceful"; }
        if (!SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get()) {
            if (SaodgConfig.PRESET.get() != SaodgConfig.Preset.STANDALONE) { return "saodg.ui.formal_preset"; }
            if (!SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get()) { return "saodg.ui.development_disabled"; }
        }
        if (!data.healthy()) { return "saodg.ui.storage_unavailable"; }
        return switch (allocator.availability(reservationLimit())) {
            case AVAILABLE -> "";
            case CONCURRENT_LIMIT -> "saodg.error.concurrent_limit";
            case NO_FREE_SLOT -> runs.values().stream().map(run -> run.cleanupWait).filter(reason -> !reason.isEmpty()).findFirst().orElse("saodg.error.slots_cleaning");
            case QUARANTINED -> "saodg.error.slots_quarantined";
        };
    }

    public UUID startLobby(ServerPlayer actor, long revision) throws IOException {
        return startLobby(actor, revision, new java.security.SecureRandom().nextLong(), true);
    }

    /** Explicit seeds always generate their exact requested layout. */
    public UUID startLobby(ServerPlayer actor, long revision, long seed) throws IOException {
        return startLobby(actor, revision, seed, false);
    }

    private UUID startLobby(ServerPlayer actor, long revision, long seed, boolean useBackground) throws IOException {
        assertThread();
        requireOnlineActor(actor);
        String environmentBlocker = startEnvironmentBlocker();
        if (!environmentBlocker.isEmpty()) { throw new IllegalStateException(environmentBlocker); }
        Lobby lobby = requireLobby(actor.getUUID());
        if (!lobby.owner().equals(actor.getUUID())) { throw new IllegalStateException("saodg.ui.owner_only"); }
        if (lobby.revision() != revision) { throw new IllegalStateException("saodg.ui.stale_context"); }
        if (!lobby.ready().containsAll(lobby.members())) { throw new IllegalStateException("saodg.party.waiting_ready"); }
        Lobby.Roster roster = lobby.freeze(actor.getUUID(), revision);
        if (!roster.selection().contentVersion().equals(catalog.snapshot().hash())) { throw new IllegalStateException("saodg.error.content_changed"); }
        if (roster.members().size() > SaodgConfig.MAX_PLAYERS.get()) { throw new IllegalStateException("saodg.error.busy"); }
        var snapshot = catalog.snapshot();
        var definition = snapshot.dungeons().get(roster.selection().dungeonId());
        if (definition == null) { throw new IllegalStateException("saodg.error.content"); }
        if ((!SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get() && roster.members().size() < definition.minimumPlayers()) || roster.members().size() > definition.maximumPlayers()) {
            throw new IllegalStateException("saodg.progression.party_size");
        }
        if (profiles.detected() && (!nativeExperienceAvailable() || !nativeExperience.ownerAvailable())) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
        requireEntryMembers(roster.members());
        requireProgressionMembers(actor, roster.members(), definition, roster.selection().difficulty());
        String admission = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get() ? "" : cn.saodg.integration.kubejs.BridgeRegistry.admission(server,
                new cn.saodg.api.AdmissionPolicy.Request(lobby.id(), roster.revision(), roster.selection().dungeonId(), roster.selection().difficulty(), roster.members()),
                SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER);
        if (!admission.isEmpty()) { throw new IllegalStateException(admission); }
        if (lobbies.get(lobby.id()) != lobby || roster.members().stream().anyMatch(id -> playerRuns.containsKey(id) || returns.containsKey(id))) {
            throw new IllegalStateException("saodg.error.busy");
        }
        // Script admission is an external callback. Recheck its possible side effects before reserving a slot.
        requireEntryMembers(roster.members());
        requireProgressionMembers(actor, roster.members(), definition, roster.selection().difficulty());
        if (SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get()) {
            int active = runs.values().stream().filter(r -> r.record.rewardsEnabled && r.record.phase != RunPhase.RETURNING && r.record.phase != RunPhase.CLEANING && r.record.phase != RunPhase.CLOSED)
                    .mapToInt(r -> r.record.members.size()).sum();
            rewards.ensureRunCapacity(roster.members().size(), active);
        }
        if (runs.values().stream().anyMatch(r -> !r.record.background && r.record.phase == RunPhase.GENERATING)) { throw new IllegalStateException("saodg.error.generation_busy"); }
        backgroundDifficulty = roster.selection().difficulty(); backgroundSelectionRestored = true;
        RuntimeRun spare = backgroundRun();
        if (!useBackground || !backgroundPregenerationEnabled() || spare == null
                || !spare.record.dungeonId.equals(definition.id()) || !spare.record.difficulty.equals(backgroundDifficulty)
                || !spare.record.contentHash.equals(snapshot.hash())) { spare = null; }
        var preparedPlan = spare == null && useBackground && backgroundPregenerationEnabled()
                ? takePreparedPlan(roster.selection().difficulty()) : null;
        long layoutStarted = System.nanoTime();
        Layout layout = spare != null ? spare.layout : preparedPlan != null ? preparedPlan.layout()
                : new LayoutGenerator().generate(seed, snapshot.hash(), definition.sequences().get(roster.selection().difficulty()), snapshot.pool(definition));
        long layoutNanos = System.nanoTime() - layoutStarted;
        var encounterTuning = SaodgConfig.DIFFICULTY.get(roster.selection().difficulty()).snapshot()
                .withProfile(cn.saodg.infrastructure.content.EncounterProfiles.load(roster.selection().difficulty()));
        int nativeXpReserve = 0;
        if (profiles.detected()) {
            nativeXpReserve = nativeExperienceBudget(layout, snapshot, encounterTuning) + SaodgConfig.eventSettings().maximumEnemies();
            int activeReserve = runs.values().stream().filter(run -> run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY || run.record.phase.isCombatTimed())
                    .mapToInt(run -> Math.max(0, run.record.nativeExperienceReserved - run.record.confirmedEnemyDeaths.size())).sum();
            if (!nativeExperience.hasCapacity(nativeXpReserve + activeReserve)) { throw new IllegalStateException("saodg.native_xp.capacity"); }
        }
        String rewardPort = "saodg:native";
        if (SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && SaodgConfig.PRESET.get() != SaodgConfig.Preset.STANDALONE) {
            var port = cn.saodg.integration.kubejs.BridgeRegistry.wallet(server);
            if (port == null) { throw new IllegalStateException("saodg.reward.adapter_unavailable"); } rewardPort = port.id();
        }
        boolean materials = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get();
        String rewardProfile = materials ? definition.developmentMaterialRewardProfile() : definition.rewardProfile();
        if (rewardProfile.isEmpty() || !snapshot.rewards().containsKey(rewardProfile)) { throw new IllegalStateException("saodg.reward.material_profile_missing"); }
        if (materials && !rewards.boundMaterialPortReady(rewardPort)) { throw new IllegalStateException("saodg.reward.binding_port_unavailable"); }
        boolean nativeEntities = SaodgConfig.NATIVE_ENCOUNTER_MOBS.get() && cn.saodg.integration.NativeEncounterEntities.packPresent();
        if (nativeEntities && !cn.saodg.integration.NativeEncounterEntities.available()) { throw new IllegalStateException("saodg.native_mobs.unavailable"); }
        UUID runId = spare == null ? UUID.randomUUID() : spare.record.id;
        var lease = spare == null ? allocator.reserve(runId, reservationLimit()) : allocator.snapshot().get(spare.record.slot);
        RunRecord record = new RunRecord(runId, lease.slot(), roster.members(), layout, snapshot, definition, roster.selection().difficulty());
        record.dimensionNumber = spare == null ? reserveDimensionNumber() : spare.record.dimensionNumber;
        record.dimensionCreated = spare != null && spare.record.dimensionCreated;
        record.rewardsEnabled = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        record.rewardTuning = SaodgConfig.rewardTuning();
        record.eventSettings = SaodgConfig.eventSettings(); record.interactiveEvents = true;
        record.encounterTuning = encounterTuning;
        record.vanillaEnemies = SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get()
                || cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(encounterTuning.enemyType())
                || encounterTuning.profile().roster().stream().anyMatch(e -> cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(e.entity()));
        record.nativeEntities = nativeEntities;
        record.legacyKillObjectives = SaodgConfig.ALLOW_LEGACY_KILL_OBJECTIVES.get();
        record.nativeExperienceReserved = nativeXpReserve;
        record.rewardPort = rewardPort;
        record.rewardProfile = rewardProfile;
        RuntimeRun runtime = new RuntimeRun(record, layout, snapshot); runtime.generationStart = ticks;
        for (UUID member : roster.members()) {
            record.memberProfiles.put(member, profiles.profileTag(member));
            record.displayNames.put(member, server.getPlayerList().getPlayer(member).getGameProfile().getName());
            var party = profiles.party(member); if (party.known()) { runtime.socialTeams.put(member, party.value().socialId()); }
        }
        // Validate and materialize writes before recording reservations or teleporting.
        long preparationStarted = System.nanoTime();
        long preparationNanos;
        List<StructurePlacer.Write> writes;
        try {
            writes = spare == null && preparedPlan == null ? StructurePlacer.prepare(dimension(), record.slot, layout, snapshot) : List.of();
        } catch (RuntimeException error) {
            allocator.transition(record.slot, runId, SlotAllocator.State.CLEANING);
            allocator.transition(record.slot, runId, SlotAllocator.State.FREE);
            throw error;
        }
        if (spare != null && spare.record.phase == RunPhase.READY) { record.phase = RunPhase.READY; }
        if (spare != null) {
            try { preparedPlans.consume(layout.seed()); }
            catch (IOException error) { Saodg.LOGGER.warn("SAODG consumed blueprint retention cleanup pending", error); }
        }
        runs.put(runId, runtime);
        for (UUID member : roster.members()) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            CompoundTag entry = new CompoundTag(); entry.putUUID("id", member); entry.putUUID("run", runId);
            if (deathRisk(player) && deathRiskConfirmed(player, lobby)) runtime.protectedMembers.add(member);
            entry.put("location", ReturnLocation.capture(player).save()); returns.put(member, entry);
            playerRuns.put(member, runId);
        }
        checkpoint(); // No block or player write happens before this verified barrier.
        try {
            if (spare != null) { runtime.placer = spare.placer; }
            else {
                ServerLevel world = openTemporaryWorld(record);
                runtime.placer = preparedPlan != null ? preparedPlan.placer(world, runId, record.slot) : new StructurePlacer(world, runId, writes);
                runtime.placer.prioritizeEntrance(record.slot, layout, snapshot);
            }
        } catch (IOException | RuntimeException error) {
            abort(runId, "dimension_creation_error");
            if (level(runtime) == null) { quarantine(runtime, "dimension_creation_error"); }
            throw error;
        }
        preparationNanos = System.nanoTime() - preparationStarted;
        Saodg.LOGGER.info("SAODG run reserved: id={}, slot={}, dimension={}, members={}, seed={}, writes={}", runId, record.slot, record.dimensionKey().location(),
                record.members.size(), layout.seed(), runtime.placer.remaining());
        Saodg.LOGGER.info("SAODG generation plan: id={}, layoutMs={}, preparationMs={}, inspectedPositions={}, finalNonAirWrites={}", runId,
                layoutNanos / 1_000_000.0, preparationNanos / 1_000_000.0, runtime.placer.inspectionCount(), runtime.placer.remaining());
        lobbies.remove(lobby.id()); lobbyExpiry.remove(lobby.id());
        notifyRun(runtime, "saodg.run.generating", runId.toString());
        return runId;
    }

    private Lobby requireLobby(UUID player) {
        Lobby lobby = lobbyFor(player); if (lobby == null) { throw new IllegalStateException("saodg.error.no_lobby"); }
        if (lobbyRemaining(lobby.id()) == 0) { expireLobby(lobby); throw new IllegalStateException("saodg.lobby.expired"); }
        return lobby;
    }

    private long reserveDimensionNumber() {
        long next = Math.incrementExact(data.state().getLong("last_dimension_number"));
        data.state().putLong("last_dimension_number", next);
        return next;
    }

    private ServerLevel openTemporaryWorld(RunRecord record) throws IOException {
        var world = temporaryWorlds.open(record, true);
        record.dimensionCreated = true;
        checkpoint();
        return world;
    }

    private void restoreTemporaryWorld(RuntimeRun run) throws IOException {
        if (run.record.dimensionNumber == 0 || run.record.dimensionDisposing || level(run) != null) { return; }
        if (!run.record.dimensionCreated && !temporaryWorlds.exists(run.record)) {
            if (server.getLevel(run.record.dimensionKey()) != null) { throw new IOException("dungeon dimension already registered"); }
            run.record.dimensionDisposing = true;
        } else {
            temporaryWorlds.open(run.record, false);
            run.record.dimensionCreated = true;
        }
    }

    public void tick() {
        assertThread(); ticks++;
        if (stopped) { return; }
        invitations.entrySet().removeIf(entry -> invitationFor(entry.getKey()) == null);
        cn.saodg.platform.forge.ProjectileDebits.tick(this, server);
        rewards.tick();
        if (itemReturns != null) { itemReturns.tick(); }
        ui.tick();
        for (var entry : new ArrayList<>(pendingRespawns.entrySet())) {
            if (server.getTickCount() < entry.getValue()) { continue; }
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player != null && player.connection != null && player.connection.player == player) {
                pendingRespawns.remove(entry.getKey());
                try { loggedIn(player); }
                catch (Exception error) {
                    Saodg.LOGGER.error("SAODG deferred respawn recovery pending for {}", entry.getKey(), error);
                    player.connection.disconnect(Component.translatable("saodg.error.return_pending"));
                }
            } else if (server.getTickCount() - entry.getValue() > 100) {
                pendingRespawns.remove(entry.getKey());
                if (player != null && player.connection != null) { player.connection.disconnect(Component.translatable("saodg.error.return_pending")); }
            }
        }
        encounters.confirmParticipation();
        try { encounters.confirmDeaths(); }
        catch (IOException error) { Saodg.LOGGER.error("SAODG death confirmation could not persist", error); }
        if (server.getTickCount() % 100 == 0) { queueCompletionExperience(); }
        if (nativeExperience != null) { nativeExperience.tick(); }
        for (UUID id : new ArrayList<>(lobbies.keySet())) {
            if (lobbyExpiry.getOrDefault(id, 0L) <= ticks) {
                expireLobby(lobbies.get(id));
            } else if (lobbyExpiry.get(id) - ticks == 600) {
                broadcast(lobbies.get(id).members(), "saodg.lobby.expiring");
            }
        }
        boolean worldJobUsed = false;
        // Reserve three slices out of four for admission; cleanup still advances in the fourth.
        boolean generationPriority = ticks % 4 != 0 && runs.values().stream().anyMatch(r -> !r.record.background && r.record.phase == RunPhase.GENERATING);
        for (RuntimeRun run : new ArrayList<>(runs.values())) {
            try {
                if (run.record.background && (run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY)) { continue; }
                if (data.healthy() && (run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY || run.record.phase.isCombatTimed()) && server.getWorldData().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) {
                    abort(run.record.id, "peaceful_difficulty"); continue;
                }
                if (run.record.nativeExperienceReserved > 0 && run.record.phase.isCombatTimed() && !nativeExperienceAvailable()) { abort(run.record.id, "native_xp_unavailable"); }
                companions.tick(run);
                projectiles.tick(run);
                if (allocator.snapshot().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED
                        && run.record.phase == RunPhase.CLEANING) { continue; }
                if (!data.healthy()) { if (ticks % 20 == 0) { emergencyReturn(run); } continue; }
                if (run.record.phase == RunPhase.GENERATING) {
                    if (run.earlyAdmitted) { holdEntrance(run); }
                    if (run.placer.stalledTicks() > SaodgConfig.GENERATION_TIMEOUT_TICKS.get()) { abort(run.record.id, "generation_timeout"); }
                    else if (!worldJobUsed) {
                        worldJobUsed = true; run.generationWorkTicks++;
                        boolean placed; long started = System.nanoTime();
                        try { placed = run.placer.tick(SaodgConfig.BLOCK_BUDGET.get()); }
                        finally { recordTiming(TimingPhase.PLACEMENT_JOB, System.nanoTime() - started); }
                        if (!run.earlyAdmitted && run.placer.entranceReady()) { admitEntrance(run); }
                        if (placed) { run.placer.openEntrance(); enter(run); }
                    }
                } else if (run.record.phase == RunPhase.READY) {
                    enter(run);
                } else if (run.record.phase == RunPhase.SETTLING) {
                    settlement().tick(run, server);
                } else if (run.record.phase == RunPhase.RETURNING) {
                    returnWatchers(run);
                    for (UUID member : run.record.members) {
                        ServerPlayer player = server.getPlayerList().getPlayer(member);
                        if (player != null && player.isAlive() && pendingReturn(run, member)) { returnPlayer(player); }
                    }
                    boolean onlinePending = run.record.members.stream().anyMatch(id -> pendingReturn(run, id) && server.getPlayerList().getPlayer(id) != null);
                    if (!onlinePending && allocator.snapshot().get(run.record.slot).state() != SlotAllocator.State.QUARANTINED) {
                        run.record.phase = RunPhase.CLEANING; run.record.revision++;
                        if (allocator.snapshot().get(run.record.slot).state() != SlotAllocator.State.CLEANING) {
                            allocator.transition(run.record.slot, run.record.id, SlotAllocator.State.CLEANING);
                        }
                        checkpoint();
                    }
                } else if (run.record.phase == RunPhase.CLEANING) {
                    if (run.record.dimensionDisposing && temporaryWorlds.disposalInProgress(run.record)) {
                        if (temporaryWorlds.pollDisposal(run.record, elapsed -> recordTiming(TimingPhase.CLEANUP_DISK, elapsed))) {
                            finishCleanup(run);
                        }
                    } else if (!worldJobUsed && !generationPriority) { worldJobUsed = true; clean(run); }
                } else if (run.record.phase.isCombatTimed()) {
                    run.record.elapsed++;
                    if (!refreshMemberStates(run)) { continue; }
                    enforceBounds(run);
                    encounters.tick(run);
                    if (run.record.phase.isCombatTimed()) {
                        if (run.record.elapsed >= run.record.limitTicks) { fail(run.record.id, "hard_timeout"); }
                        else if (!hasReturnableMember(run)) {
                            if (allRemainingMembersOffline(run)) { abort(run.record.id, "reconnect_window_expired"); }
                            else { fail(run.record.id, "party_defeated"); }
                        }
                    }
                }
            } catch (Exception error) {
                if (error instanceof CleanupJob.AssetPendingException) { run.cleanupWait = error.getMessage(); continue; }
                Saodg.LOGGER.error("SAODG run failure: {} phase={}", run.record.id, run.record.phase, error);
                try {
                    if (error instanceof StructurePlacer.ForeignContentException && run.record.phase != RunPhase.CLEANING) {
                        archiveReview(run, cn.saodg.domain.run.RunReview.Outcome.ABORTED, "preflight_foreign_content");
                        run.record.phase = RunPhase.RETURNING; run.record.revision++;
                        quarantine(run, "preflight_foreign_content");
                    } else if (run.record.phase == RunPhase.CLEANING) { quarantine(run, error instanceof StructurePlacer.ForeignContentException ? "cleanup_unrecognized_asset" : "cleanup_error"); }
                    else { abort(run.record.id, "runtime_error"); }
                } catch (Exception secondary) { Saodg.LOGGER.error("SAODG run frozen: {}", run.record.id, secondary); }
            }
        }
        encounters.synchronizePresentation();
        if (!worldJobUsed) { worldJobUsed = tickBackground(); }
        if (authoring != null) { authoring.tick(!worldJobUsed); }
        if (ticks % 200 == 0 && data.healthy()) {
            try { checkpoint(true); } catch (IOException error) { Saodg.LOGGER.error("SAODG checkpoint failed; admissions frozen", error); }
        }
    }

    private RuntimeRun backgroundRun() {
        return runs.values().stream().filter(run -> run.record.background
                && (run.record.phase == RunPhase.GENERATING || run.record.phase == RunPhase.READY)).findFirst().orElse(null);
    }

    private int reservationLimit() {
        return SaodgConfig.MAX_CONCURRENT_RUNS.get() + (backgroundRun() == null ? 0 : 1);
    }

    private cn.saodg.platform.forge.PreparedPlanCache.Plan takePreparedPlan(String difficulty) {
        try { return preparedPlans.take(dimension(), catalog.snapshot(), "saodg:ruins_01", difficulty); }
        catch (Exception error) { Saodg.LOGGER.warn("SAODG blueprint unavailable; preparing a fresh plan", error); return null; }
    }

    private boolean backgroundPregenerationEnabled() {
        return SaodgConfig.BACKGROUND_PREGENERATION.get()
                && (server.isDedicatedServer() || SaodgConfig.SINGLEPLAYER_BACKGROUND_PREGENERATION.get());
    }

    private boolean tickBackground() {
        if (!data.healthy() || ticks < backgroundRetryAfter) { return false; }
        RuntimeRun spare = backgroundRun();
        try {
            if (!backgroundSelectionRestored && backgroundPregenerationEnabled()) {
                backgroundDifficulty = preparedPlans.restoredDifficulty(catalog.snapshot().hash(), "saodg:ruins_01");
                backgroundSelectionRestored = true;
            }
            if (spare != null && (!backgroundPregenerationEnabled()
                    || !spare.record.contentHash.equals(catalog.snapshot().hash())
                    || !spare.record.difficulty.equals(backgroundDifficulty))) {
                abort(spare.record.id, "background_invalidated");
                return true;
            }
            // Three unused instances in total: at most one has world blocks; the others are disk-only plans.
            if (backgroundPregenerationEnabled() && ticks % 200 == 0) {
                try {
                    var snapshot = catalog.snapshot(); var definition = snapshot.dungeons().get("saodg:ruins_01");
                    int target = 3;
                    if (definition != null && definition.sequences().containsKey(backgroundDifficulty)
                            && preparedPlans.count(snapshot.hash(), definition.id(), backgroundDifficulty) < target) {
                        var layout = new LayoutGenerator().generate(new java.security.SecureRandom().nextLong(), snapshot.hash(),
                                definition.sequences().get(backgroundDifficulty), snapshot.pool(definition));
                        preparedPlans.add(dimension(), definition.id(), backgroundDifficulty, new cn.saodg.platform.forge.PreparedPlanCache.Plan(
                                layout, StructurePlacer.prepare(dimension(), 0, layout, snapshot)));
                        return true;
                    }
                } catch (Exception error) {
                    backgroundRetryAfter = ticks + 1200;
                    Saodg.LOGGER.warn("SAODG blueprint refill deferred", error); return true;
                }
            }
            if (!backgroundPregenerationEnabled() || !startEnvironmentBlocker().isEmpty()) { return false; }
            if (spare == null) {
                // Leave a physical slot available for a nonmatching or explicitly seeded start.
                if (allocator.snapshot().values().stream().filter(l -> l.state() == SlotAllocator.State.FREE).count() < 2
                        || runs.values().stream().anyMatch(r -> r.record.phase == RunPhase.GENERATING || r.record.background)) { return false; }
                var snapshot = catalog.snapshot();
                var definition = snapshot.dungeons().get("saodg:ruins_01");
                if (definition == null || !definition.sequences().containsKey(backgroundDifficulty)) { return false; }
                var plan = preparedPlans.peek(dimension(), snapshot, definition.id(), backgroundDifficulty);
                if (plan == null) {
                    var generated = new LayoutGenerator().generate(new java.security.SecureRandom().nextLong(), snapshot.hash(),
                            definition.sequences().get(backgroundDifficulty), snapshot.pool(definition));
                    plan = new cn.saodg.platform.forge.PreparedPlanCache.Plan(generated, StructurePlacer.prepare(dimension(), 0, generated, snapshot));
                    preparedPlans.add(dimension(), definition.id(), backgroundDifficulty, plan);
                }
                var layout = plan.layout();
                UUID id = UUID.randomUUID();
                var lease = allocator.reserve(id, SaodgConfig.MAX_CONCURRENT_RUNS.get());
                var record = new RunRecord(id, lease.slot(), List.of(), layout, snapshot, definition, backgroundDifficulty, true);
                record.dimensionNumber = reserveDimensionNumber();
                spare = new RuntimeRun(record, layout, snapshot); spare.generationStart = ticks;
                runs.put(id, spare);
                checkpoint(); // Persist ownership and the cleanup manifest before touching the world.
                spare.placer = plan.placer(openTemporaryWorld(record), id, record.slot);
                spare.placer.prioritizeEntrance(record.slot, layout, snapshot);
                return true;
            }
            if (spare.record.phase == RunPhase.READY) { return false; }
            int budget = SaodgConfig.BACKGROUND_BLOCK_BUDGET.get();
            // Background chunk priming is deliberately serial and may wait on entity IO.
            // Measure stalled working ticks, not elapsed generation time, so slow slices can keep progressing.
            long timeout = 20L * SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
            spare.generationWorkTicks++;
            if (spare.placer.stalledTicks() > timeout) { abort(spare.record.id, "generation_timeout"); return true; }
            long started = System.nanoTime();
            boolean placed;
            try { placed = spare.placer.tick(budget, 1, SaodgConfig.BACKGROUND_GENERATION_SLICE_MS.get()); }
            finally { recordTiming(TimingPhase.PLACEMENT_JOB, System.nanoTime() - started); }
            if (placed) {
                Saodg.LOGGER.info("SAODG background placement stages: id={}, stats={}", spare.record.id, spare.placer.stats());
                spare.placer.openEntrance(); spare.record.phase = RunPhase.READY; spare.record.revision++; checkpoint(); }
            return true;
        } catch (Exception error) {
            backgroundRetryAfter = ticks + 1200;
            Saodg.LOGGER.error("SAODG background generation failed", error);
            if (spare != null && runs.containsKey(spare.record.id)) {
                try {
                    if (error instanceof StructurePlacer.ForeignContentException || level(spare) == null) {
                        spare.record.phase = RunPhase.RETURNING; spare.record.revision++;
                        quarantine(spare, level(spare) == null ? "dimension_creation_error" : "preflight_foreign_content");
                    } else { abort(spare.record.id, "runtime_error"); }
                } catch (Exception recovery) { Saodg.LOGGER.error("SAODG background recovery pending", recovery); }
            }
            return true;
        }
    }

    private void holdEntrance(RuntimeRun run) throws IOException {
        for (UUID member : run.record.members) {
            var player = server.getPlayerList().getPlayer(member);
            if (player == null || player.level() != level(run)) { continue; }
            var room = encounters.roomAt(run, player.blockPosition());
            if (room == null || room.index() != 0) { teleportToRoom(run, player, 0); }
        }
    }

    private void admitEntrance(RuntimeRun run) throws IOException {
        // Return markers and RESERVED slot ownership were already persisted before the first block write.
        for (UUID member : run.record.members) { requireArrivalMember(run, server.getPlayerList().getPlayer(member)); }
        var players = run.record.members.stream().map(id -> server.getPlayerList().getPlayer(id)).toList();
        companions.prepareEntry(run, players);
        run.earlyAdmitted = true;
        for (var player : players) {
            var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
            var marker = persisted.getCompound("saodg"); marker.putUUID("active_run", run.record.id);
            marker.put("return_location", returns.get(player.getUUID()).getCompound("location").copy());
            persisted.put("saodg", marker); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
            player.setGameMode(GameType.ADVENTURE); teleportToRoom(run, player, 0);
        }
        checkpoint();
        notifyRun(run, "saodg.run.entrance_wait");
    }

    private void enter(RuntimeRun run) throws IOException {
        RunRecord record = run.record;
        record.phase = RunPhase.READY; record.revision++; checkpoint();
        List<ServerPlayer> players = new ArrayList<>();
        for (UUID member : record.members) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            requireArrivalMember(run, player);
            players.add(player);
        }
        if (!run.earlyAdmitted) { companions.prepareEntry(run, players); }
        var entrance = run.layout.rooms().get(0);
        BlockPos pos = StructurePlacer.world(record.slot, entrance, run.snapshot.rooms().get(entrance.definitionId()),
                run.snapshot.rooms().get(entrance.definitionId()).arrival());
        if (!ReturnLocation.safe(level(run), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)) { throw new IOException("unsafe dungeon entrance"); }
        var firstLink = run.layout.links().stream().filter(link -> link.a() == 0 || link.b() == 0).findFirst().orElseThrow();
        var facing = Layout.port(entrance, firstLink.a() == 0 ? firstLink.portA() : firstLink.portB()).facing();
        float arrivalYaw = (float) (Math.toDegrees(Math.atan2(facing.dz, facing.dx)) - 90);
        for (ServerPlayer player : players) {
            // Native companion storage is an integration callback; recheck before changing the player's world/mode.
            requireArrivalMember(run, player);
            CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
            CompoundTag dungeon = persisted.getCompound("saodg"); dungeon.putUUID("active_run", record.id);
            dungeon.put("return_location", returns.get(player.getUUID()).getCompound("location").copy());
            persisted.put("saodg", dungeon); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
            player.setGameMode(GameType.ADVENTURE);
            if (!run.earlyAdmitted) { controlledTeleport(player, level(run), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, arrivalYaw, 0); }
            if (player.level() != level(run)) { throw new IOException("entry teleport rejected"); }
        }
        record.phase = RunPhase.EXPLORING; record.revision++; record.discovered.add(0); record.completed.add(0);
        allocator.transition(record.slot, record.id, SlotAllocator.State.ACTIVE); checkpoint();
        encounters.entered(run);
        Saodg.LOGGER.info("SAODG placement stages: id={}, stats={}", record.id, run.placer.stats());
        Saodg.LOGGER.info("SAODG run entered: id={}, generationTicks={}, tickets={}", record.id,
                ticks - run.generationStart, run.placer.ticketCount());
        notifyRun(run, "saodg.run.entered");
    }

    private void requireArrivalMember(RuntimeRun run, ServerPlayer player) throws IOException {
        if (player == null || server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive() || player.hasDisconnected()
                || player.isPassenger() || player.isSleeping() || player.isSpectator() || pendingRespawns.containsKey(player.getUUID())
                || cn.saodg.platform.forge.AssetGuard.frozen(player) || cn.saodg.platform.forge.AssetGuard.writing(player) || run.record.eliminated.contains(player.getUUID())
                || !run.record.id.equals(playerRuns.get(player.getUUID())) || !pendingReturn(run, player.getUUID())
                || InstanceServiceDimension.isDungeon(player.level().dimension()) && !run.earlyAdmitted) { throw new IOException("saodg.error.busy"); }
        if (run.record.nativeExperienceReserved > 0) {
            String readiness = nativeExperience == null ? "saodg.native_xp.owner_unavailable" : nativeExperience.readiness(player);
            if (!readiness.isEmpty()) { throw new IOException(readiness); }
        }
        var downed = profiles.downed(player.getUUID());
        if (!downed.known() || downed.value()) { throw new IOException("saodg.integration.member_unavailable"); }
        String reason = progression.rejection(player, run.snapshot.dungeons().get(run.record.dungeonId), run.record.difficulty);
        if (!reason.isEmpty()) { throw new IOException(reason); }
        boolean drops = !player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                || !level(run).getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        if (!safeArrival(drops, run.protectedMembers.contains(player.getUUID()),
                cn.saodg.platform.forge.InstanceEvents.defeatGuardReady())) {
            throw new IOException("saodg.error.death_assets");
        }
    }

    static boolean safeArrival(boolean drops, boolean accepted, boolean guard) {
        return !drops || accepted && guard;
    }

    /** No global game-rule writes or inventory copies. Use the existing elimination and deferred return path. */
    public boolean protectDefeat(ServerPlayer player) {
        assertThread();
        UUID member = player.getUUID();
        RuntimeRun run = runForPlayer(member);
        if (run == null || !run.record.members.contains(member) || !inWorld(run, player)
                || !pendingReturn(run, member) || server.getPlayerList().getPlayer(member) != player) return false;
        if (!run.protectedMembers.contains(member)
                && player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return false;
        if (run.record.eliminated.add(member)) {
            if (run.record.phase.isCombatTimed() && run.record.confirmedPlayerDeaths.add(member)) {
                run.record.deaths++;
                notifyRun(run, "saodg.run.member_died", player.getDisplayName(), run.record.deaths);
            }
            try {
                checkpoint();
                companions.requestReturn(run, member);
            } catch (IOException | RuntimeException error) {
                Saodg.LOGGER.error("SAODG defeat return pending for {}", member, error);
            }
        }
        pendingRespawns.putIfAbsent(member, server.getTickCount() + 1L);
        return true;
    }

    public void abort(UUID runId, String reason) throws IOException {
        assertThread(); RuntimeRun run = runs.get(runId);
        if (run == null) { throw new IllegalArgumentException("saodg.error.unknown_run"); }
        if (run.record.phase == RunPhase.CLOSED || run.record.phase == RunPhase.RETURNING || run.record.phase == RunPhase.CLEANING) { return; }
        archiveReview(run, reason.equals("all_left") ? cn.saodg.domain.run.RunReview.Outcome.WITHDRAWN : cn.saodg.domain.run.RunReview.Outcome.ABORTED, reason);
        run.record.phase = RunPhase.ABORTED; run.record.reason = reason; run.record.revision++; checkpoint();
        Saodg.LOGGER.warn("SAODG run aborted: id={}, reason={}, elapsed={}, generationTicks={}, remainingWrites={}", runId,
                reason, run.record.elapsed, ticks - run.generationStart, run.placer == null ? -1 : run.placer.remaining());
        run.record.phase = RunPhase.RETURNING; run.record.revision++; checkpoint();
        notifyRun(run, "saodg.run.aborted", reason);
    }

    public void fail(UUID runId, String reason) throws IOException {
        assertThread(); RuntimeRun run = runs.get(runId);
        if (run == null || !run.record.phase.isCombatTimed()) { return; }
        archiveReview(run, cn.saodg.domain.run.RunReview.Outcome.FAILED, reason);
        run.record.phase = RunPhase.FAILED; run.record.reason = reason; run.record.revision++; checkpoint();
        notifyRun(run, "saodg.run.failed", reason);
        cn.saodg.platform.forge.DungeonSounds.party(server, run, cn.saodg.platform.forge.DungeonSounds.Cue.DEFEAT);
        run.record.phase = RunPhase.RETURNING; run.record.revision++; checkpoint();
    }

    public void leave(ServerPlayer player) throws IOException {
        assertThread(); requireOnlineActor(player); deathRiskConfirmations.remove(player.getUUID());
        try {
            if (returnAuthoringVisitor(player)) { return; }
        } catch (Exception error) { throw new IOException("authoring return pending", error); }
        assertThread(); UUID id = playerRuns.get(player.getUUID());
        if (id == null) {
            Lobby lobby = lobbyFor(player.getUUID());
            if (lobby != null) {
                if (lobby.owner().equals(player.getUUID())) {
                    lobbies.remove(lobby.id()); lobbyExpiry.remove(lobby.id()); broadcast(lobby.members(), "saodg.lobby.closed");
                } else {
                    List<UUID> members = new ArrayList<>(lobby.members()); members.remove(player.getUUID());
                    Lobby next = lobby.configure(lobby.owner(), lobby.revision(), lobby.selection(), members); lobbies.put(next.id(), next);
                    lobbyActivity(next);
                    broadcast(next.members(), "saodg.lobby.changed", next.revision());
                }
                return;
            }
            if (returns.containsKey(player.getUUID())) { returnPlayer(player); return; }
            throw new IllegalStateException("saodg.error.no_run");
        }
        RuntimeRun run = runs.get(id); run.record.eliminated.add(player.getUUID()); checkpoint();
        companions.requestReturn(run, player.getUUID());
        returnPlayer(player);
        if (run.record.members.stream().allMatch(run.record.eliminated::contains)) {
            if (run.record.phase == RunPhase.SETTLING) { run.record.phase = RunPhase.RETURNING; run.record.revision++; checkpoint(); }
            else { abort(id, "all_left"); }
        }
    }

    public void loggedOut(ServerPlayer player) {
        deathRiskConfirmations.remove(player.getUUID());
        ui.remove(player.getUUID());
        adminConfig.remove(player.getUUID());
        UUID member = player.getUUID(); RuntimeRun run = runs.get(playerRuns.get(member));
        if (run != null && !run.record.eliminated.contains(member)) {
            reconnectUntil.putIfAbsent(member, ticks + SaodgConfig.RECONNECT_WINDOW_TICKS.get());
            run.disconnectedSince.putIfAbsent(member, ticks);
        }
    }
    public void respawned(ServerPlayer player) {
        assertThread(); pendingRespawns.put(player.getUUID(), server.getTickCount() + 1L);
    }

    public void loggedIn(ServerPlayer player) throws IOException {
        if (nativeExperience != null) { nativeExperience.audit(player); }
        if (itemReturns != null) { itemReturns.audit(player); }
        rewards.reconcile(player);
        if (itemReturns != null) { itemReturns.reconcile(player); }
        try { if (returnAuthoringVisitor(player)) { return; } }
        catch (Exception error) { throw new IOException("authoring login return pending", error); }
        assertThread(); UUID member = player.getUUID(); CompoundTag marker = returns.get(member);
        if (marker != null && marker.getBoolean("watch")) { returnPlayer(player); return; }
        if (marker == null) {
            if (InstanceServiceDimension.isDungeon(player.level().dimension())) { emergencySpawnReturn(player); }
            return;
        }
        RuntimeRun run = marker.hasUUID("run") ? runs.get(marker.getUUID("run")) : null;
        if (run == null || !run.record.members.contains(member) || run.record.eliminated.contains(member)
                || !reconnectUntil.containsKey(member) || reconnectUntil.get(member) < ticks
                || !(run.record.phase.isCombatTimed() || run.record.phase == RunPhase.SETTLING
                    && run.rewardChest != null && server.getTickCount() < run.rewardUntil && player.isAlive())) {
            if (run != null) { run.record.eliminated.add(member); checkpoint(); }
            returnPlayer(player); return;
        }
        playerRuns.put(member, run.record.id);
        encounters.rejoined(run, player);
        Long disconnectedAt = run.disconnectedSince.remove(member);
        if (disconnectedAt != null) {
            // Native player state does not tick offline. Preserve elapsed online watchdog time.
            long paused = Math.max(0, ticks - disconnectedAt);
            run.downedSince.computeIfPresent(member, (id, since) -> since + paused);
            run.uncertainSince.computeIfPresent(member, (id, since) -> since + paused);
        }
        reconnectUntil.remove(member);
    }

    boolean pendingReturn(RuntimeRun run, UUID member) {
        CompoundTag marker = returns.get(member);
        return marker != null && marker.hasUUID("run") && marker.getUUID("run").equals(run.record.id);
    }

    public void returnPlayer(ServerPlayer player) throws IOException {
        assertThread(); CompoundTag marker = returns.get(player.getUUID());
        if (marker == null) { return; }
        if (player.connection == null || player.connection.player != player) { throw new IOException("player connection is not yet attached to the current player object"); }
        ReturnLocation location = ReturnLocation.load(marker.getCompound("location")).safeDestination(server, player);
        boolean watching = marker.getBoolean("watch");
        if (watching) { player.setCamera(player); }
        ServerLevel level = server.getLevel(location.dimension());
        controlledTeleport(player, level, location.x(), location.y(), location.z(), location.yaw(), location.pitch());
        if (player.level() != level || player.position().distanceToSqr(location.x(), location.y(), location.z()) > 4) { throw new IOException("return teleport rejected"); }
        player.setGameMode(location.gameMode());
        player.getInventory().setChanged();
        if (watching) { PlayerReturnConfirmation.saveAndConfirm(player, location); }
        else { PlayerReturnConfirmation.saveAndConfirm(player, location, "active_run", "return_location"); }
        returns.remove(player.getUUID()); playerRuns.remove(player.getUUID()); reconnectUntil.remove(player.getUUID());
        for (RuntimeRun run : runs.values()) { run.disconnectedSince.remove(player.getUUID()); }
        checkpoint(); player.sendSystemMessage(Component.translatable("saodg.run.returned"));
    }

    private void clean(RuntimeRun run) throws IOException {
        if (allocator.snapshot().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED) { return; }
        returnWatchers(run);
        if (run.record.dimensionNumber > 0 && level(run) != null && !level(run).players().isEmpty()) {
            throw new CleanupJob.AssetPendingException("saodg.error.return_pending");
        }
        if (run.record.dimensionDisposing) {
            startDisposal(run);
            return;
        }
        if (!companions.settled(run)) { return; }
        if (!projectiles.readyForCleanup(run)) { return; }
        if (nativeExperience == null && (run.record.nativeExperienceReserved > 0 || !run.record.nativeExperienceLinks.isEmpty())
                || nativeExperience != null && !nativeExperience.canRelease(run.record.id)) { return; }
        run.cleanupWait = "";
        if (pointsExperience != null) { pointsExperience.tick(run.record); }
        if (run.cleanup == null) {
            run.cleanup = new CleanupJob(level(run), run.record, entity -> {
                if (entity instanceof cn.saodg.platform.forge.entity.DungeonMarker marker
                        && marker.getPersistentData().hasUUID("run") && run.record.id.equals(marker.getPersistentData().getUUID("run"))) {
                    return true;
                }
                if (settlement().ownsChest(run, entity)) { return true; }
                if (entity instanceof cn.saodg.platform.forge.entity.DungeonMathNpc npc && run.record.id.equals(npc.runId()) && encounters.math().owns(npc)) { return true; }
                if (entity instanceof cn.saodg.platform.forge.entity.DungeonKey && run.record.pendingKeys.containsValue(entity.getUUID())) { return true; }
                if (pointsExperience != null && pointsExperience.settleEntity(run.record, entity)) { return true; }
                if (projectiles.canRemove(run, entity)) { return true; }
                if (cn.saodg.integration.NativeEncounterEntities.disposableLegacyArrow(run.record, entity)) { return true; }
                if (!isRegisteredEnemy(run, entity) || entity.isVehicle() || entity.isPassenger()) { return false; }
                for (var stack : ((LivingEntity) entity).getAllSlots()) {
                    if (!stack.isEmpty()) {
                        var registration = run.record.managed.get(entity.getUUID());
                        if (cn.saodg.platform.forge.RoomEnemyTypes.disposableSupportEquipment(entity, registration)) { return true; }
                        return run.record.nativeEntities && cn.saodg.integration.NativeEncounterEntities.matches(entity)
                                && entity instanceof net.minecraft.world.entity.Mob mob && !mob.canPickUpLoot()
                                && !registration.equipmentHash().isEmpty()
                                && cn.saodg.integration.NativeEncounterEntities.matchesBirthEquipment((LivingEntity) entity, registration.equipmentHash());
                    }
                }
                return true;
            }, blockEntity -> encounters.secrets().ownsLootChest(run, blockEntity));
        }
        boolean cleaned; long cleanupStarted = System.nanoTime();
        try { cleaned = run.cleanup.tick(SaodgConfig.cleanupBudget()); }
        finally { recordTiming(TimingPhase.CLEANUP_JOB, System.nanoTime() - cleanupStarted); }
        if (cleaned && pointsExperience != null && !pointsExperience.settled(run.record.id)) {
            throw new CleanupJob.AssetPendingException("saodg.points.cleanup_wait");
        }
        if (cleaned) {
            if (run.record.dimensionNumber > 0) {
                if (run.placer != null) { run.placer.close(); }
                run.cleanup.close();
                run.record.dimensionDisposing = true;
                checkpoint();
                startDisposal(run);
                return;
            } else {
                long saveStarted = System.nanoTime();
                try { level(run).getChunkSource().save(true); }
                finally { recordTiming(TimingPhase.CHUNK_SAVE, System.nanoTime() - saveStarted); }
            }
            finishCleanup(run);
        }
    }

    private void startDisposal(RuntimeRun run) throws IOException {
        long started = System.nanoTime();
        try { temporaryWorlds.startDisposal(run.record); }
        finally { recordTiming(TimingPhase.CLEANUP_WORLD_CLOSE, System.nanoTime() - started); }
    }

    private void finishCleanup(RuntimeRun run) throws IOException {
        run.record.phase = RunPhase.CLOSED; run.record.revision++;
        allocator.transition(run.record.slot, run.record.id, SlotAllocator.State.FREE);
        if (run.placer != null) { run.placer.close(); }
        if (run.cleanup != null) { run.cleanup.close(); }
        run.record.members.forEach(member -> playerRuns.remove(member, run.record.id));
        entityRuns.entrySet().removeIf(entry -> entry.getValue().equals(run.record.id));
        encounters.closed(run.record.id, run.record.members);
        companions.closed(run);
        projectiles.closed(run);
        runs.remove(run.record.id); checkpoint();
        Saodg.LOGGER.info("SAODG run cleaned and slot released: id={}, dimension={}", run.record.id, run.record.dimensionKey().location());
    }

    public void quarantine(RuntimeRun run, String reason) throws IOException {
        allocator.transition(run.record.slot, run.record.id, SlotAllocator.State.QUARANTINED);
        run.record.reason = reason;
        if (run.placer != null) { run.placer.close(); }
        if (run.cleanup != null) { run.cleanup.close(); }
        checkpoint(); Saodg.LOGGER.error("SAODG slot {} quarantined for run {}: {}", run.record.slot, run.record.id, reason);
    }
    public void retryCleanup(UUID actor, UUID runId, String reason) throws IOException {
        assertThread(); var run = runs.get(runId);
        if (!data.healthy() || run == null || reason == null || reason.isBlank()) { throw new IllegalStateException("saodg.error.unknown_run"); }
        var lease = allocator.snapshot().get(run.record.slot);
        if (lease.state() != SlotAllocator.State.QUARANTINED || !runId.equals(lease.runId())) {
            throw new IllegalStateException("slot is not this run's quarantine");
        }
        restoreTemporaryWorld(run);
        allocator.retryCleanup(run.record.slot, runId);
        if (run.placer != null) { run.placer.close(); } if (run.cleanup != null) { run.cleanup.close(); run.cleanup = null; }
        run.record.phase = RunPhase.RETURNING; run.record.reason = "cleanup_retry:" + reason; run.record.revision++; checkpoint();
        companions.retry(run);
        Saodg.LOGGER.warn("SAODG administrator {} requests cleanup reinspection of {}: {}", actor, runId, reason);
    }

    private boolean allRemainingMembersOffline(RuntimeRun run) {
        List<UUID> remaining = run.record.members.stream().filter(id -> !run.record.eliminated.contains(id)).toList();
        return !remaining.isEmpty() && remaining.stream().allMatch(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private boolean hasReturnableMember(RuntimeRun run) {
        if (encounters.hasPendingPlayerDeath(run.record.id)) { return true; }
        for (UUID member : run.record.members) {
            if (run.record.eliminated.contains(member)) { continue; }
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player != null && player.isAlive()) { return true; }
            if (player == null && reconnectUntil.getOrDefault(member, -1L) >= ticks) { return true; }
        }
        return false;
    }

    private boolean refreshMemberStates(RuntimeRun run) throws IOException {
        for (UUID id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null || run.record.eliminated.contains(id)) { continue; }
            var state = profiles.downed(id);
            if (!state.known()) {
                run.uncertainSince.putIfAbsent(id, ticks);
                if (ticks - run.uncertainSince.get(id) > 200) { abort(run.record.id, "member_state_unknown"); return false; }
            } else {
                run.uncertainSince.remove(id);
                if (state.value()) {
                    run.downedSince.putIfAbsent(id, ticks);
                    if (ticks - run.downedSince.get(id) > profiles.downedWindow() + 200L) { abort(run.record.id, "downed_state_timeout"); return false; }
                } else { run.downedSince.remove(id); }
            }
            if (ticks % 20 == 0 && profiles.detected()) {
                var party = profiles.party(id);
                if (party.known()) {
                    String previous = run.socialTeams.put(id, party.value().socialId());
                    if (previous != null && !previous.equals(party.value().socialId())) { player.sendSystemMessage(Component.translatable("saodg.integration.party_changed")); }
                }
            }
        }
        return true;
    }

    private void enforceBounds(RuntimeRun run) throws IOException {
        for (UUID member : run.record.members) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player == null || !player.isAlive() || run.record.eliminated.contains(member)) { continue; }
            if (player.level() != level(run) || !inside(run, player.blockPosition())) {
                var room = run.layout.rooms().get(0); var def = run.snapshot.rooms().get(room.definitionId());
                BlockPos p = StructurePlacer.world(run.record.slot, room, def, def.arrival());
                controlledTeleport(player, level(run), p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
            }
            run.record.present.merge(member, 1L, Long::sum);
        }
    }

    public boolean inside(RuntimeRun run, BlockPos position) {
        return run.record.regions.stream().anyMatch(r ->
                position.getY() >= r.baseY() && position.getY() < Math.max(112, r.baseY() + r.height())
                        && Math.floorDiv(position.getX() - run.record.slot * 1024, r.stride()) == r.cell().x()
                        && Math.floorDiv(position.getZ(), r.stride()) == r.cell().z());
    }

    public void checkpoint() throws IOException { checkpoint(false); }

    private void checkpoint(boolean periodic) throws IOException {
        assertThread();
        long started = System.nanoTime();
        try { checkpointState(periodic); }
        finally { recordTiming(TimingPhase.CHECKPOINT, System.nanoTime() - started); }
    }
    private void checkpointState(boolean periodic) throws IOException {
        ListTag records = new ListTag(); runs.values().forEach(r -> records.add(r.record.save())); data.state().put("runs", records);
        ListTag pending = new ListTag(); returns.values().forEach(r -> pending.add(r.copy())); data.state().put("returns", pending);
        ListTag leases = new ListTag();
        allocator.snapshot().values().stream().sorted(Comparator.comparingInt(SlotAllocator.Lease::slot)).forEach(lease -> {
            CompoundTag entry = new CompoundTag(); entry.putInt("slot", lease.slot()); entry.putString("state", lease.state().name());
            if (lease.runId() != null) { entry.putUUID("run", lease.runId()); } leases.add(entry);
        });
        data.state().put("slots", leases);
        rewards.writeLedger();
        if (periodic) {
            if (!data.periodicCheckpoint()) { return; }
        } else { data.checkpoint(); }
        rewards.checkpointConfirmed();
        reviews.checkpointConfirmed();
    }

    public void stop() {
        assertThread(); stopped = true;
        encounters.stopPresentation();
        if (authoring != null) { authoring.stop(); }
        for (RuntimeRun run : new ArrayList<>(runs.values())) {
            try { abort(run.record.id, "server_stopping"); emergencyReturn(run); }
            catch (Exception error) { Saodg.LOGGER.error("SAODG stop recovery pending for {}", run.record.id, error); }
            finally { if (run.placer != null) { run.placer.close(); } if (run.cleanup != null) { run.cleanup.close(); } }
        }
        temporaryWorlds.stop();
        SERVICES.remove(server);
        cn.saodg.platform.forge.AssetGuard.stopped(server);
        cn.saodg.platform.forge.ProjectileDebits.stopped(server);
        cn.saodg.integration.sao.SaoSkillHooks.stopped(server);
        cn.saodg.integration.sao.SaoAbilityItems.stopped(server);
        cn.saodg.application.InstanceMessages.stopped(server);
        cn.saodg.integration.sao.SaoProfessionAreaHooks.stopped(server);
        cn.saodg.integration.sao.SaoEpicHooks.stopped(server);
        cn.saodg.integration.sao.SaoIceBowHooks.stopped(server);
        cn.saodg.integration.sao.SaoRescueHooks.stopped(server);
        cn.saodg.integration.sao.SaoPetAssetHooks.stopped(server);
        cn.saodg.integration.tacz.TaczOrigins.stopped(server);
        companions.close();
        cn.saodg.integration.kubejs.BridgeRegistry.remove(server);
    }

    private void emergencyReturn(RuntimeRun run) {
        try { returnWatchers(run); }
        catch (IOException error) { Saodg.LOGGER.error("SAODG watch return pending: {}", run.record.id, error); }
        for (UUID member : run.record.members) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player != null && player.isAlive() && pendingReturn(run, member)) {
                try { returnPlayer(player); } catch (Exception error) { Saodg.LOGGER.error("SAODG return pending for {}", member, error); }
            }
        }
        if (run.placer != null) { run.placer.close(); }
    }

    private void emergencySpawnReturn(ServerPlayer player) throws IOException {
        var spawn = server.overworld().getSharedSpawnPos();
        ReturnLocation destination = new ReturnLocation(net.minecraft.world.level.Level.OVERWORLD,
                spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0, GameType.SURVIVAL).safeDestination(server, player);
        controlledTeleport(player, server.overworld(), destination.x(), destination.y(), destination.z(), 0, 0);
    }
    private boolean returnAuthoringVisitor(ServerPlayer player) throws Exception {
        if (authoring != null) { return authoring.recoverVisitor(player); }
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG); var dungeon = persisted.getCompound("saodg");
        if (!dungeon.contains("authoring_return", Tag.TAG_COMPOUND)) { return false; }
        ReturnLocation original = ReturnLocation.load(dungeon.getCompound("authoring_return")); ReturnLocation destination = original.safeDestination(server);
        if (player.connection == null || player.connection.player != player) { throw new IOException("authoring return waits for current connection"); }
        controlledTeleport(player, server.getLevel(destination.dimension()), destination.x(), destination.y(), destination.z(), destination.yaw(), destination.pitch());
        player.setGameMode(original.gameMode());
        if (!player.level().dimension().equals(destination.dimension()) || player.position().distanceToSqr(destination.x(), destination.y(), destination.z()) > 4) { throw new IOException("authoring fallback return rejected"); }
        PlayerReturnConfirmation.saveAndConfirm(player, destination);
        PlayerReturnConfirmation.saveAndConfirm(player, destination, "authoring_return"); return true;
    }

    private UUID controlledTeleportPlayer;
    public boolean isControlledTeleport(Entity entity) { return entity != null && entity.getUUID().equals(controlledTeleportPlayer); }
    private void controlledTeleport(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        UUID previous = controlledTeleportPlayer; controlledTeleportPlayer = player.getUUID();
        try {
            player.teleportTo(level, x, y, z, yaw, pitch); player.fallDistance = 0;
            if (player.level() == level && player.position().distanceToSqr(x, y, z) <= 4) {
                cn.saodg.platform.forge.DungeonSounds.personal(player, cn.saodg.platform.forge.DungeonSounds.Cue.TELEPORT);
            }
        }
        finally { controlledTeleportPlayer = previous; }
    }

    private ServerLevel dimension() {
        ServerLevel level = server.getLevel(InstanceServiceDimension.KEY);
        if (level == null) { throw new IllegalStateException("saodg.error.dimension"); } return level;
    }
    private void assertThread() { if (!server.isSameThread()) { throw new IllegalStateException("server-thread-only mutation"); } }
    private void broadcast(Collection<UUID> members, String key, Object... args) {
        for (UUID id : members) { var player = server.getPlayerList().getPlayer(id); if (player != null) { player.sendSystemMessage(Component.translatable(key, args)); } }
    }
}
