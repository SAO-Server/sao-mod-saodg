package cn.saodg.application;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.api.NativeExperiencePort;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.BiPredicate;

/** Native XP outbox: a durable death link or certified clear precedes READY; player receipts precede acknowledgement. */
public final class NativeExperienceService {
    public record Result(boolean confirmed, String reason) {}
    private record Capture(UUID run, UUID encounter, UUID player, int amount, String type, String name, LivingDeathEvent event, long tick) {}
    private final MinecraftServer server;
    private final NativeExperiencePort assets;
    private final BooleanSupplier worldHealthy;
    private final Predicate<NativeExperienceRecord> confirmedDeath;
    private final BiPredicate<UUID, UUID> deliveryAllowed;
    private final Path directory;
    private final Map<UUID, NativeExperienceRecord> entries = new LinkedHashMap<>();
    private final Map<String, UUID> kills = new HashMap<>();
    private final Set<UUID> active = new LinkedHashSet<>();
    private final Map<UUID, Integer> pendingByPlayer = new HashMap<>();
    private final Map<UUID, Set<UUID>> byRun = new HashMap<>();
    private final Map<UUID, Map<LivingDeathEvent, Capture>> captures = new HashMap<>();
    private final Set<UUID> durableReady = new HashSet<>(), recovered = new HashSet<>(), inFlight = new HashSet<>(), receiptConflicts = new HashSet<>();
    private final Map<UUID, Long> retryAfter = new HashMap<>();
    private final Map<UUID, String> lastFailure = new HashMap<>();
    private boolean healthy = true;
    private int pending;
    private long applicationTick = -1;
    private int applications;

    public NativeExperienceService(MinecraftServer server, NativeExperiencePort assets, BooleanSupplier worldHealthy,
                                   Predicate<NativeExperienceRecord> knownDeathRequest, Predicate<NativeExperienceRecord> confirmedDeath, BiPredicate<UUID, UUID> deliveryAllowed) throws IOException {
        this(server, assets, worldHealthy, knownDeathRequest, confirmedDeath, deliveryAllowed, server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/native_xp"));
    }
    /** Separate injected directory keeps runtime/fault fixtures out of the live owner's journal. */
    public NativeExperienceService(MinecraftServer server, NativeExperiencePort assets, BooleanSupplier worldHealthy,
                                   Predicate<NativeExperienceRecord> knownDeathRequest, Predicate<NativeExperienceRecord> confirmedDeath,
                                   BiPredicate<UUID, UUID> deliveryAllowed, Path directory) throws IOException {
        this.server = server; this.assets = assets; this.worldHealthy = worldHealthy; this.confirmedDeath = confirmedDeath; this.deliveryAllowed = deliveryAllowed;
        this.directory = directory;
        Path manifest = directory.resolve("manifest.nbt");
        if (Files.isSymbolicLink(directory) || Files.isSymbolicLink(directory.getParent()) || Files.isSymbolicLink(manifest)) { throw new IOException("linked native XP storage preserved"); }
        var header = new AtomicNbtStore(manifest).load();
        if (header == null) {
            if (Files.exists(directory)) { try (var files = Files.list(directory)) { if (files.findAny().isPresent()) { throw new IOException("native XP manifest missing; files preserved"); } } }
            header = new CompoundTag(); header.putInt("schema", 1); header.putString("format", "saodg:native_xp_v1"); new AtomicNbtStore(manifest).save(header);
        }
        if (!header.contains("schema", Tag.TAG_INT) || header.getInt("schema") != 1 || !header.getString("format").equals("saodg:native_xp_v1")) { throw new IOException("unknown native XP manifest"); }
        try (var paths = Files.walk(directory, 2)) {
            var iterator = paths.filter(Files::isRegularFile).iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next(); if (path.equals(manifest)) { continue; } String name = path.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    if (!Files.isRegularFile(path.resolveSibling(name.substring(0, name.length() - 4)))) { throw new IOException("orphan native XP temporary file preserved"); } continue;
                }
                if (!name.endsWith(".nbt")) { continue; }
                if (Files.isSymbolicLink(path) || Files.isSymbolicLink(path.getParent()) || Files.size(path) > 64 * 1024) { throw new IOException("unsupported native XP file/capacity"); }
                var entry = NativeExperienceRecord.load(new AtomicNbtStore(path).load());
                if (!path.normalize().equals(path(entry.id).normalize()) || entries.put(entry.id, entry) != null || kills.put(key(entry.run, entry.enemy), entry.id) != null) { throw new IOException("duplicate/misplaced native XP request"); }
                if (entry.state != NativeExperienceRecord.State.WAITING_DEATH && entry.state != NativeExperienceRecord.State.CANCELLED) { durableReady.add(entry.id); }
                byRun.computeIfAbsent(entry.run, ignored -> new HashSet<>()).add(entry.id);
                if (!terminal(entry)) { addPending(entry); }
                if (entry.state == NativeExperienceRecord.State.INTENT || entry.state == NativeExperienceRecord.State.APPLIED_UNCONFIRMED) { recovered.add(entry.id); }
            }
        }
        if (pending > 8192) { throw new IOException("native XP pending capacity exceeded; source preserved"); }
        for (var entry : entries.values()) {
            if (entry.state == NativeExperienceRecord.State.WAITING_DEATH) {
                if (!knownDeathRequest.test(entry)) { throw new IOException("orphan/unrecognized native XP death intent preserved"); }
                entry.state = confirmedDeath.test(entry) ? NativeExperienceRecord.State.READY : NativeExperienceRecord.State.CANCELLED;
                persist(entry); if (entry.state == NativeExperienceRecord.State.CANCELLED) { removePending(entry); }
            }
            if (uncertain(entry)) {
                UUID lock = AssetGuard.owner(server, entry.player); if (lock == null || lock.equals(entry.id)) { AssetGuard.lock(server, entry.player, entry.id); }
            }
        }
    }
    private static String key(UUID run, UUID enemy) { return run + ":" + enemy; }
    private static boolean terminal(NativeExperienceRecord entry) { return entry.state == NativeExperienceRecord.State.CONFIRMED || entry.state == NativeExperienceRecord.State.CANCELLED; }
    private void addPending(NativeExperienceRecord entry) { if (active.add(entry.id)) { pending++; pendingByPlayer.merge(entry.player, 1, Integer::sum); } }
    private void removePending(NativeExperienceRecord entry) {
        if (active.remove(entry.id)) { pending--; pendingByPlayer.computeIfPresent(entry.player, (id, count) -> count <= 1 ? null : count - 1); }
    }
    private static boolean uncertain(NativeExperienceRecord entry) { return entry.state == NativeExperienceRecord.State.INTENT || entry.state == NativeExperienceRecord.State.APPLIED_UNCONFIRMED || entry.state == NativeExperienceRecord.State.CONFLICT; }
    private Path path(UUID id) { String name = id.toString(); return directory.resolve(name.substring(0, 2)).resolve(name + ".nbt"); }
    private void persist(NativeExperienceRecord entry) throws IOException {
        if (!healthy) { throw new IOException("native XP journal frozen"); }
        Path path = path(entry.id);
        if (Files.isSymbolicLink(path) || Files.isSymbolicLink(path.getParent())) { healthy = false; throw new IOException("linked native XP storage preserved"); }
        try {
            new AtomicNbtStore(path).save(entry.save());
            if (entry.state != NativeExperienceRecord.State.WAITING_DEATH && entry.state != NativeExperienceRecord.State.CANCELLED) { durableReady.add(entry.id); }
        } catch (IOException error) { healthy = false; throw error; }
    }
    public boolean healthy() { return healthy; }
    public boolean ownerAvailable() { return assets.available(); }
    public String owner() { return assets.id(); }
    public String readiness(ServerPlayer player) { return assets.readiness(player); }
    public boolean receiptConflict(UUID player) { return receiptConflicts.contains(player); }
    public boolean hasCapacity(int reserve) { return healthy && reserve >= 0 && (long) pending + reserve <= 8192; }
    public int pending(UUID player) { return Math.max(receiptConflicts.contains(player) ? 1 : 0, pendingByPlayer.getOrDefault(player, 0)); }
    public NativeExperienceRecord entry(UUID id) { return entries.get(id); }
    /** Read-only explanation: querying status never attempts an XP or player-data write. */
    public String pendingReason(ServerPlayer player) {
        assertThread();
        if (!healthy || !worldHealthy.getAsBoolean()) { return "saodg.native_xp.unavailable"; }
        if (receiptConflicts.contains(player.getUUID())) { return "saodg.native_xp.conflict"; }
        var pending = pendingEntries(player.getUUID());
        if (pending.isEmpty()) { return "saodg.native_xp.none"; }
        if (!assets.available() || pending.stream().anyMatch(entry -> !assets.id().equals(entry.owner))) { return "saodg.native_xp.owner_unavailable"; }
        if (player.isSpectator()) { return "saodg.native_xp.spectator_wait"; }
        if (!player.isAlive() || player.hasDisconnected()) { return "saodg.native_xp.player_pending"; }
        var lock = AssetGuard.owner(server, player.getUUID());
        var entry = pending.stream().filter(value -> value.id.equals(lock)).findFirst().orElse(pending.get(0));
        if (entry.state == NativeExperienceRecord.State.CONFLICT) { return "saodg.native_xp.conflict"; }
        if (entry.state == NativeExperienceRecord.State.WAITING_DEATH || !durableReady.contains(entry.id)) { return "saodg.native_xp.death_pending"; }
        if (lock != null && !lock.equals(entry.id) || AssetGuard.writing(player)) { return "saodg.native_xp.asset_wait"; }
        if (!deliveryAllowed.test(entry.run, player.getUUID())) { return "saodg.native_xp.delivery_wait"; }
        if (player.isUsingItem()) { return "saodg.reward.finish_item_use"; }
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { return "saodg.reward.close_container"; }
        if (uncertain(entry)) { return "saodg.native_xp.unconfirmed"; }
        return lastFailure.getOrDefault(entry.id, "saodg.native_xp.automatic");
    }
    public boolean canRelease(UUID run) { return byRun.getOrDefault(run, Set.of()).stream().map(entries::get).filter(entry -> entry.state != NativeExperienceRecord.State.CANCELLED).allMatch(entry -> durableReady.contains(entry.id)); }

    /** Called exactly at the original ExternalKillXp -> PlayerData.xp call, after native eligibility/amount calculation. */
    public void capture(InstanceService.RuntimeRun run, RunRecord.ManagedEntity registration, ServerPlayer player, int amount, LivingDeathEvent event) {
        assertThread();
        if (!healthy || !assets.available() || amount < 1 || run.record.confirmedEnemyDeaths.contains(registration.id())) { return; }
        if (amount > NativeExperienceRecord.maximumAmount(registration.entityType())) { healthy = false; Saodg.LOGGER.error("SAODG native XP amount {} exceeds pinned owner bound for run {} enemy {}; new admission disabled", amount, run.record.id, registration.id()); return; }
        var candidates = captures.get(registration.id());
        if (candidates != null) { candidates.entrySet().removeIf(entry -> entry.getKey().isCanceled()); }
        if (captures.size() >= 512 && candidates == null || candidates != null && candidates.size() >= 8 && !candidates.containsKey(event)) {
            healthy = false; Saodg.LOGGER.error("SAODG native XP capture capacity reached; new admission disabled"); return;
        }
        if (candidates == null) { candidates = new java.util.IdentityHashMap<>(); captures.put(registration.id(), candidates); }
        if (candidates.containsKey(event)) { return; }
        String name = event.getEntity().getName().getString(); if (name.length() > 128) { name = name.substring(0, 128); }
        candidates.put(event, new Capture(run.record.id, registration.encounterId(), player.getUUID(), amount, registration.entityType(), name, event, server.getTickCount()));
    }
    public UUID seal(InstanceService.RuntimeRun run, RunRecord.ManagedEntity registration, LivingDeathEvent event, UUID actor, UUID sourceRun) throws IOException {
        assertThread(); var candidates = captures.remove(registration.id()); var capture = candidates == null ? null : candidates.get(event);
        if (candidates != null && candidates.values().stream().anyMatch(other -> !other.event().isCanceled()
                && (capture == null || other.amount() != capture.amount() || !other.player().equals(capture.player()) || !other.run().equals(capture.run()) || !other.encounter().equals(capture.encounter())))) {
            throw new IOException("ambiguous native XP death captures; no recipient/amount guessed");
        }
        if (capture == null || capture.event() != event || capture.event().getEntity() != event.getEntity() || !capture.run().equals(run.record.id)
                || !capture.encounter().equals(registration.encounterId()) || !capture.player().equals(actor) || !run.record.id.equals(sourceRun)
                || !run.record.members.contains(actor)) { return null; }
        var existingId = kills.get(key(run.record.id, registration.id()));
        if (existingId != null) {
            var existing = entries.get(existingId);
            if (!existing.player.equals(actor) || existing.amount != capture.amount() || !existing.encounter.equals(registration.encounterId()) || existing.state == NativeExperienceRecord.State.CANCELLED) { throw new IOException("conflicting native XP kill identity"); }
            return existingId;
        }
        if (!worldHealthy.getAsBoolean() || !hasCapacity(1)) { throw new IOException("saodg.native_xp.unavailable"); }
        var entry = new NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), run.record.id, registration.id(), registration.encounterId(), actor,
                capture.amount(), capture.type(), assets.id(), capture.name());
        entries.put(entry.id, entry); kills.put(key(entry.run, entry.enemy), entry.id); byRun.computeIfAbsent(entry.run, ignored -> new HashSet<>()).add(entry.id);
        addPending(entry); persist(entry); return entry.id;
    }
    /** Only a durably archived, explicitly certified clear can authorize this separate bonus. */
    public void enqueueCompletion(NativeExperienceRecord request) throws IOException {
        assertThread();
        if (!cn.saodg.domain.reward.CompletionExperience.TYPE.equals(request.type) || !confirmedDeath.test(request)) {
            throw new IOException("completion XP lacks certified result");
        }
        var existing = entries.get(request.id);
        if (existing != null) {
            if (!existing.fingerprint.equals(request.fingerprint) || !existing.commit.equals(request.commit)
                    || existing.state == NativeExperienceRecord.State.CANCELLED) { throw new IOException("conflicting completion XP obligation"); }
            if (!durableReady.contains(existing.id)) { persist(existing); }
            return;
        }
        if (!worldHealthy.getAsBoolean() || !hasCapacity(1) || kills.containsKey(key(request.run, request.enemy))) {
            throw new IOException("saodg.native_xp.capacity");
        }
        request.state = NativeExperienceRecord.State.READY;
        entries.put(request.id, request); kills.put(key(request.run, request.enemy), request.id);
        byRun.computeIfAbsent(request.run, ignored -> new HashSet<>()).add(request.id);
        addPending(request); persist(request);
    }
    /** The caller has just confirmed the shared run/death/link checkpoint. */
    public void confirm(UUID id) throws IOException {
        if (id == null) { return; } assertThread(); var entry = entries.get(id);
        if (entry == null || !worldHealthy.getAsBoolean() || !confirmedDeath.test(entry)) { throw new IOException("native XP lacks confirmed death link"); }
        if (entry.state == NativeExperienceRecord.State.WAITING_DEATH) { entry.state = NativeExperienceRecord.State.READY; persist(entry); }
        if (!durableReady.contains(entry.id)) { throw new IOException("native XP READY checkpoint unconfirmed"); }
    }
    private Result conflict(ServerPlayer player, NativeExperienceRecord entry) {
        AssetGuard.lock(server, player.getUUID(), entry.id); entry.state = NativeExperienceRecord.State.CONFLICT;
        try { persist(entry); } catch (IOException error) { Saodg.LOGGER.error("SAODG native XP conflict checkpoint pending: {}", entry.id, error); }
        return new Result(false, "saodg.native_xp.conflict");
    }
    public Result claim(ServerPlayer player, UUID id) {
        Result result = claimChecked(player, id);
        var entry = entries.get(id);
        if (entry != null && entry.player.equals(player.getUUID())) {
            if (result.confirmed()) { lastFailure.remove(id); }
            else { lastFailure.put(id, result.reason()); }
        }
        return result;
    }
    private Result claimChecked(ServerPlayer player, UUID id) {
        assertThread(); var entry = entries.get(id);
        if (entry == null || !entry.player.equals(player.getUUID()) || player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive()) { return new Result(false, "saodg.reward.not_owner"); }
        if (player.hasDisconnected() || player.isSpectator()) { return new Result(false, "saodg.native_xp.player_pending"); }
        if (entry.state == NativeExperienceRecord.State.CONFIRMED) { return new Result(true, "saodg.native_xp.already"); }
        if (!healthy || !worldHealthy.getAsBoolean() || !assets.available() || !assets.id().equals(entry.owner)) { return new Result(false, "saodg.native_xp.owner_unavailable"); }
        if (!durableReady.contains(entry.id) || entry.state == NativeExperienceRecord.State.CANCELLED || entry.state == NativeExperienceRecord.State.WAITING_DEATH) { return new Result(false, "saodg.native_xp.death_pending"); }
        if (entry.state == NativeExperienceRecord.State.CONFLICT || receiptConflicts.contains(player.getUUID())) { return new Result(false, "saodg.native_xp.conflict"); }
        if (applicationTick != server.getTickCount()) { applicationTick = server.getTickCount(); applications = 0; }
        UUID other = AssetGuard.owner(server, player.getUUID());
        if (applications >= 2 || other != null && !other.equals(id) || AssetGuard.writing(player) || !deliveryAllowed.test(entry.run, player.getUUID()) || !inFlight.add(player.getUUID())) { return new Result(false, "saodg.reward.busy"); }
        applications++;
        try {
            var external = cn.saodg.integration.kubejs.BridgeRegistry.externalAssets(player);
            AssetGuard.lock(server, player.getUUID(), id); var receipt = assets.receipt(player, entry);
            if (receipt == NativeExperiencePort.Receipt.CONFLICT) { return conflict(player, entry); }
            if (receipt == NativeExperiencePort.Receipt.NONE) {
                if (entry.state != NativeExperienceRecord.State.READY && (!recovered.contains(id) || !assets.freshBefore(player, entry))) { return conflict(player, entry); }
                var plan = assets.prepare(player, entry);
                if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
                external.run();
                if (entry.state == NativeExperienceRecord.State.READY) {
                    if (!assets.saveBaseline(player, entry, plan)) { AssetGuard.unlock(server, player.getUUID(), id); return new Result(false, "saodg.native_xp.unconfirmed"); }
                    external.run();
                    entry.before = plan.before().copy(); entry.inventoryBefore = plan.inventory(); entry.expectedXp = plan.expectedXp(); entry.state = NativeExperienceRecord.State.INTENT; persist(entry);
                } else if (!entry.before.equals(plan.before()) || !entry.inventoryBefore.equals(plan.inventory()) || entry.expectedXp != plan.expectedXp()) { return conflict(player, entry); }
                external.run();
                recovered.remove(id); entry.state = NativeExperienceRecord.State.APPLIED_UNCONFIRMED; persist(entry); external.run(); assets.apply(player, entry);
            }
            external.run();
            var confirmation = assets.saveAndConfirm(player, entry);
            if (confirmation == NativeExperiencePort.Confirmation.CONFLICT) { return conflict(player, entry); }
            if (confirmation != NativeExperiencePort.Confirmation.CONFIRMED) { persist(entry); return new Result(false, "saodg.native_xp.unconfirmed"); }
            external.run();
            var previous = entry.state; entry.state = NativeExperienceRecord.State.CONFIRMED;
            try { persist(entry); } catch (IOException error) { entry.state = previous; throw error; }
            removePending(entry); AssetGuard.unlock(server, player.getUUID(), id);
            try { assets.prune(player, entry); } catch (Exception error) { Saodg.LOGGER.debug("SAODG native XP receipt cleanup deferred: {}", id, error); }
            try { assets.committed(player); } catch (Exception error) { Saodg.LOGGER.debug("SAODG native XP status sync deferred: {}", id, error); }
            if (cn.saodg.domain.reward.CompletionExperience.TYPE.equals(entry.type)) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("saodg.native_xp.completion_awarded", entry.amount));
            }
            // Automatic per-kill commits are visible in SAO growth; do not flood chat on catch-up.
            return new Result(true, "saodg.native_xp.applied_short");
        } catch (Exception error) {
            if ("saodg.native_xp.conflict".equals(error.getMessage())) { return conflict(player, entry); }
            if (entry.state == NativeExperienceRecord.State.READY) { AssetGuard.unlock(server, player.getUUID(), id); }
            retryAfter.put(id, (long) server.getTickCount() + 100);
            if (uncertain(entry)) { Saodg.LOGGER.error("SAODG native XP remains unconfirmed: {}", id, error); }
            return new Result(false, error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : "saodg.native_xp.unconfirmed");
        } finally { inFlight.remove(player.getUUID()); }
    }
    public void audit(ServerPlayer player) {
        assertThread();
        try {
            var root = player.getPersistentData();
            if (root.contains(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG) && !root.contains(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { receiptConflicts.add(player.getUUID()); return; }
            var persisted = root.getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
            if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { receiptConflicts.add(player.getUUID()); return; }
            var own = persisted.getCompound("saodg");
            if (own.contains("native_xp_receipts") && !own.contains("native_xp_receipts", Tag.TAG_COMPOUND)) { receiptConflicts.add(player.getUUID()); return; }
            var receipts = own.getCompound("native_xp_receipts");
            for (String key : receipts.getAllKeys()) {
                var entry = entries.get(UUID.fromString(key));
                if (entry == null || !entry.player.equals(player.getUUID()) || !durableReady.contains(entry.id) || assets.receipt(player, entry) != NativeExperiencePort.Receipt.MATCH) { receiptConflicts.add(player.getUUID()); return; }
                if (entry.state == NativeExperienceRecord.State.CONFIRMED) { try { assets.prune(player, entry); } catch (Exception error) { Saodg.LOGGER.debug("SAODG confirmed native XP receipt cleanup deferred: {}", entry.id, error); } }
            }
        } catch (RuntimeException error) {
            Saodg.LOGGER.warn("SAODG native XP receipt audit failed for player {}; flagging conflict", player.getUUID(), error);
            receiptConflicts.add(player.getUUID());
        }
    }
    public void tick() {
        assertThread(); captures.values().forEach(candidates -> candidates.entrySet().removeIf(entry -> server.getTickCount() - entry.getValue().tick() > 40 || entry.getValue().event().isCanceled()));
        captures.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        if (!healthy || !worldHealthy.getAsBoolean()) { return; }
        var waiting = active.stream().map(entries::get).filter(entry -> entry.state != NativeExperienceRecord.State.WAITING_DEATH && entry.state != NativeExperienceRecord.State.CONFLICT
                        && server.getPlayerList().getPlayer(entry.player) != null)
                .sorted(Comparator.comparingInt(entry -> entry.id.equals(AssetGuard.owner(server, entry.player)) ? 0 : uncertain(entry) ? 1 : 2)).toList();
        for (var entry : waiting) {
            if (applications >= 2 && applicationTick == server.getTickCount()) { break; }
            if (retryAfter.getOrDefault(entry.id, 0L) > server.getTickCount()) { continue; }
            var player = server.getPlayerList().getPlayer(entry.player); if (player == null || player.hasDisconnected() || player.isSpectator()) { continue; }
            var result = claim(player, entry.id); if (!result.confirmed()) { retryAfter.put(entry.id, (long) server.getTickCount() + 100); }
        }
    }
    public void reconcile(ServerPlayer player) {
        audit(player);
        for (var entry : pendingEntries(player.getUUID()).stream().sorted(Comparator.comparingInt(entry -> entry.id.equals(AssetGuard.owner(server, player.getUUID())) ? 0 : uncertain(entry) ? 1 : 2)).toList()) {
            claim(player, entry.id); if (AssetGuard.owner(server, player.getUUID()) != null || applications >= 2 && applicationTick == server.getTickCount()) { break; }
        }
    }
    public java.util.List<NativeExperienceRecord> pendingEntries(UUID player) { return active.stream().map(entries::get).filter(entry -> entry.player.equals(player)).toList(); }
    private void assertThread() { if (!server.isSameThread()) { throw new IllegalStateException("native XP requires owning server thread"); } }
}
