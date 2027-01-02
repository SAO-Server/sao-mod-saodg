package cn.saodg.application;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.ItemReturnRecord;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.NativeItemReturnPort;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Sharded origin tombstones outlive map slots. They coordinate inventory returns without minting a reward. */
public final class ItemReturnService {
    public record Result(boolean confirmed, String reason) {}
    private final MinecraftServer server;
    private final Path directory;
    private final NativeItemReturnPort assets;
    private final BooleanSupplier worldHealthy;
    private final Predicate<UUID> deliveryAllowed;
    private final Map<UUID, ItemReturnRecord> entries = new LinkedHashMap<>();
    private final Map<UUID, UUID> origins = new HashMap<>();
    private final Set<UUID> durable = new HashSet<>(), recovered = new HashSet<>(), inFlight = new HashSet<>();
    private final Map<UUID, Long> retryAfter = new HashMap<>();
    private boolean healthy = true;
    private int pendingCount;
    private final Set<UUID> receiptConflicts = new HashSet<>();
    private final Map<UUID, Integer> deliveredNotices = new HashMap<>();
    private long applicationTick = -1;
    private int applicationsThisTick;
    public ItemReturnService(MinecraftServer server, NativeItemReturnPort assets, BooleanSupplier worldHealthy, Predicate<UUID> deliveryAllowed) throws IOException {
        this.server = server; this.assets = assets; this.worldHealthy = worldHealthy; this.deliveryAllowed = deliveryAllowed;
        directory = server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/item_returns");
        Path manifest = directory.resolve("manifest.nbt"); var manifestStore = new AtomicNbtStore(manifest); CompoundTag header = manifestStore.load();
        if (header == null) {
            if (Files.exists(directory)) { try (var files = Files.list(directory)) { if (files.findAny().isPresent()) { throw new IOException("return manifest missing; existing files preserved"); } } }
            header = new CompoundTag(); header.putInt("schema", 1); header.putString("format", "saodg:item_returns_v1"); manifestStore.save(header);
        }
        if (header.getInt("schema") != 1 || !header.getString("format").equals("saodg:item_returns_v1")) { throw new IOException("unknown item return manifest"); }
        try (var paths = Files.walk(directory, 2)) {
            var iterator = paths.filter(Files::isRegularFile).iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next(); if (path.equals(manifest)) { continue; }
                String name = path.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    Path committed = path.resolveSibling(name.substring(0, name.length() - 4));
                    if (!Files.isRegularFile(committed)) { throw new IOException("orphan return temporary file preserved: " + path); } continue;
                }
                if (!name.endsWith(".nbt")) { continue; }
                if (Files.isSymbolicLink(path) || Files.isSymbolicLink(path.getParent()) || Files.size(path) > 256 * 1024) { throw new IOException("unsupported item return file/capacity"); }
                ItemReturnRecord entry = ItemReturnRecord.load(new AtomicNbtStore(path).load());
                if (!path.normalize().equals(path(entry.id).normalize()) || entries.put(entry.id, entry) != null || origins.put(entry.origin, entry.id) != null) { throw new IOException("duplicate/misplaced item return"); }
                durable.add(entry.id);
                if (entry.state != ItemReturnRecord.State.CONFIRMED) { pendingCount++; }
                if (entry.state == ItemReturnRecord.State.INTENT || entry.state == ItemReturnRecord.State.APPLIED_UNCONFIRMED) { recovered.add(entry.id); }
            }
        }
        for (var entry : entries.values()) { if (uncertain(entry)) { UUID lock = AssetGuard.owner(server, entry.recipient); if (lock == null || lock.equals(entry.id)) { AssetGuard.lock(server, entry.recipient, entry.id); } } }
    }
    public boolean healthy() { return healthy; }
    public boolean receiptConflict(UUID player) { return receiptConflicts.contains(player); }
    public boolean hasCapacity(int reserve) { return healthy && reserve >= 0 && (long) pendingCount + reserve <= 8192; }
    public ItemReturnRecord origin(UUID origin) { UUID id = origins.get(origin); return id == null ? null : entries.get(id); }
    public ItemReturnRecord entry(UUID id) { return entries.get(id); }
    public boolean durable(UUID id) { return durable.contains(id); }
    private static boolean uncertain(ItemReturnRecord entry) { return entry.state == ItemReturnRecord.State.INTENT || entry.state == ItemReturnRecord.State.APPLIED_UNCONFIRMED || entry.state == ItemReturnRecord.State.CONFLICT; }
    public int pending(UUID player) { return Math.max(receiptConflicts.contains(player) ? 1 : 0, (int) entries.values().stream().filter(entry -> entry.recipient.equals(player) && entry.state != ItemReturnRecord.State.CONFIRMED).count()); }
    public List<ItemReturnRecord> pendingEntries(UUID player) {
        UUID lock = AssetGuard.owner(server, player);
        return entries.values().stream().filter(entry -> entry.recipient.equals(player) && entry.state != ItemReturnRecord.State.CONFIRMED)
                .sorted(Comparator.comparingInt(entry -> entry.id.equals(lock) ? 0 : uncertain(entry) ? 1 : 2)).toList();
    }
    /** A previous physical copy cannot return again after a chunk rollback, even when its run has closed. */
    public boolean suppressDuplicate(net.minecraft.world.entity.projectile.AbstractArrow arrow) {
        var entry = origin(arrow.getUUID()); if (entry == null || !durable.contains(entry.id) || !cn.saodg.platform.forge.ProjectileItems.supported(arrow)) { return false; }
        var marker = arrow.getPersistentData().getCompound("saodg"); var parent = arrow.getOwner();
        if (!entry.type.equals(String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(arrow.getType())))
                || !marker.hasUUID("run_id") || !marker.getUUID("run_id").equals(entry.run) || !marker.hasUUID("projectile_nonce") || !marker.getUUID("projectile_nonce").equals(entry.nonce)
                || parent != null && !parent.getUUID().equals(entry.parent) || !ProjectileService.emptyInventory(arrow) || !entry.capabilities.equals(ProjectileService.capabilityHash(arrow))) { return false; }
        String item = cn.saodg.platform.forge.ProjectileItems.hash(cn.saodg.platform.forge.ProjectileItems.payload(arrow));
        if (!item.equals(entry.itemHash) && !item.equals(entry.initialItemHash)) { return false; }
        arrow.discard(); return true;
    }
    private Path path(UUID id) { String value = id.toString(); return directory.resolve(value.substring(0, 2)).resolve(value + ".nbt"); }
    private void persist(ItemReturnRecord entry) throws IOException {
        if (!healthy) { throw new IOException("item return store frozen"); }
        Path path = path(entry.id);
        if (Files.isSymbolicLink(path) || Files.isSymbolicLink(path.getParent())) { healthy = false; throw new IOException("linked return storage preserved"); }
        try { new AtomicNbtStore(path).save(entry.save()); durable.add(entry.id); }
        catch (IOException error) { healthy = false; throw error; }
    }
    public ItemReturnRecord seal(ItemReturnRecord proposed) throws IOException {
        assertThread();
        var existing = origin(proposed.origin);
        if (existing != null) {
            if (!durable(existing.id) || !existing.run.equals(proposed.run) || !existing.nonce.equals(proposed.nonce) || !existing.parent.equals(proposed.parent) || !existing.owner.equals(proposed.owner)
                    || !existing.type.equals(proposed.type) || !existing.capabilities.equals(proposed.capabilities) || !existing.itemHash.equals(proposed.itemHash)) { throw new IOException("saodg.item_return.conflict"); }
            return existing; // The first sealed recipient wins; another touch never reassigns it.
        }
        if (!worldHealthy.getAsBoolean() || !hasCapacity(1)) { throw new IOException("saodg.item_return.unavailable"); }
        ItemReturnRecord.validatePayload(proposed.item(), proposed.itemHash);
        entries.put(proposed.id, proposed); origins.put(proposed.origin, proposed.id); pendingCount++; persist(proposed); return proposed;
    }
    private Result conflict(ServerPlayer player, ItemReturnRecord entry) {
        AssetGuard.lock(server, player.getUUID(), entry.id); entry.state = ItemReturnRecord.State.CONFLICT;
        try { persist(entry); } catch (IOException error) { Saodg.LOGGER.error("SAODG return conflict journal pending: {}", entry.id, error); }
        return new Result(false, "saodg.item_return.conflict");
    }
    public Result claim(ServerPlayer player, UUID id) {
        assertThread(); var entry = entries.get(id);
        if (entry == null || !entry.recipient.equals(player.getUUID()) || player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive()) { return new Result(false, "saodg.reward.not_owner"); }
        if (entry.state == ItemReturnRecord.State.CONFIRMED) { return new Result(true, "saodg.item_return.already"); }
        if (!healthy || !worldHealthy.getAsBoolean() || !durable.contains(id)) { return new Result(false, "saodg.item_return.unavailable"); }
        if (entry.state == ItemReturnRecord.State.CONFLICT || receiptConflicts.contains(player.getUUID())) { return new Result(false, "saodg.item_return.conflict"); }
        UUID other = AssetGuard.owner(server, player.getUUID());
        if (applicationTick != server.getTickCount()) { applicationTick = server.getTickCount(); applicationsThisTick = 0; }
        if (applicationsThisTick >= 2 || AssetGuard.writing(player) || other != null && !other.equals(id) || !deliveryAllowed.test(player.getUUID()) || !inFlight.add(player.getUUID())) { return new Result(false, "saodg.reward.busy"); }
        applicationsThisTick++;
        boolean applied = false;
        try {
            var external = cn.saodg.integration.kubejs.BridgeRegistry.externalAssets(player);
            AssetGuard.lock(server, player.getUUID(), id); var receipt = assets.receipt(player, entry);
            if (receipt == NativeItemReturnPort.Receipt.CONFLICT) { return conflict(player, entry); }
            if (receipt == NativeItemReturnPort.Receipt.NONE) {
                if (entry.state != ItemReturnRecord.State.ESCROWED && (!recovered.contains(id) || !assets.freshBefore(player, entry))) { return conflict(player, entry); }
                var plan = assets.prepare(player, entry);
                if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
                external.run();
                if (entry.state == ItemReturnRecord.State.ESCROWED) {
                    if (!assets.saveBaseline(player, plan.before())) { AssetGuard.unlock(server, player.getUUID(), id); return new Result(false, "saodg.item_return.unconfirmed"); }
                    external.run();
                    entry.beforeHash = plan.before(); entry.afterHash = plan.after(); entry.state = ItemReturnRecord.State.INTENT; persist(entry);
                } else if (!entry.beforeHash.equals(plan.before()) || !entry.afterHash.equals(plan.after())) { return conflict(player, entry); }
                external.run();
                recovered.remove(id); entry.state = ItemReturnRecord.State.APPLIED_UNCONFIRMED; plan.apply().run(); applied = true;
            } else if (entry.beforeHash.isEmpty() || entry.afterHash.isEmpty()) {
                var observed = assets.receiptTag(player, entry); entry.beforeHash = observed.getString("before"); entry.afterHash = observed.getString("after");
                entry.state = ItemReturnRecord.State.INTENT; persist(entry);
            }
            external.run();
            var confirmation = assets.saveAndConfirm(player, entry);
            if (confirmation == NativeItemReturnPort.Confirmation.CONFLICT) { return conflict(player, entry); }
            if (confirmation != NativeItemReturnPort.Confirmation.CONFIRMED) { persist(entry); return new Result(false, "saodg.item_return.unconfirmed"); }
            external.run();
            CompoundTag payload = entry.item(); entry.state = ItemReturnRecord.State.CONFIRMED; entry.forgetPayload();
            try { persist(entry); }
            catch (IOException error) { entry.state = ItemReturnRecord.State.APPLIED_UNCONFIRMED; entry.restorePayload(payload); throw error; }
            pendingCount--;
            AssetGuard.unlock(server, player.getUUID(), id);
            try { assets.pruneConfirmedReceipt(player, entry); } catch (Exception error) { Saodg.LOGGER.debug("SAODG confirmed return receipt cleanup deferred: {}", id, error); }
            player.inventoryMenu.broadcastFullState();
            if (applied) { deliveredNotices.merge(player.getUUID(), 1, Integer::sum); }
            return new Result(true, applied ? "saodg.item_return.applied" : "saodg.item_return.already");
        } catch (Exception error) {
            if (entry.state == ItemReturnRecord.State.ESCROWED) { AssetGuard.unlock(server, player.getUUID(), id); }
            retryAfter.put(id, (long) server.getTickCount() + 100);
            String reason = error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : "saodg.item_return.unconfirmed";
            if (entry.state != ItemReturnRecord.State.ESCROWED) { Saodg.LOGGER.error("SAODG item return remains unconfirmed: {}", id, error); }
            return new Result(false, reason);
        } finally { inFlight.remove(player.getUUID()); }
    }
    public void audit(ServerPlayer player) {
        assertThread();
        try {
            var root = player.getPersistentData();
            if (root.contains(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG) && !root.contains(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { receiptConflicts.add(player.getUUID()); return; }
            var namespace = root.getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
            if (namespace.contains("saodg") && !namespace.contains("saodg", Tag.TAG_COMPOUND)) { receiptConflicts.add(player.getUUID()); return; }
            var persisted = namespace.getCompound("saodg");
            if (persisted.contains("item_return_receipts") && !persisted.contains("item_return_receipts", Tag.TAG_COMPOUND)) { receiptConflicts.add(player.getUUID()); return; }
            var receipts = persisted.getCompound("item_return_receipts");
            for (String key : receipts.getAllKeys()) {
                var entry = entries.get(UUID.fromString(key));
                if (entry == null || !durable.contains(entry.id) || !entry.recipient.equals(player.getUUID()) || assets.receipt(player, entry) != NativeItemReturnPort.Receipt.MATCH) {
                    receiptConflicts.add(player.getUUID()); return;
                }
            }
        } catch (RuntimeException error) {
            Saodg.LOGGER.warn("SAODG item return receipt audit failed for player {}; flagging conflict", player.getUUID(), error);
            receiptConflicts.add(player.getUUID());
        }
    }
    public void reconcile(ServerPlayer player) {
        assertThread();
        audit(player);
        int remaining = 2;
        for (var entry : pendingEntries(player.getUUID())) {
            if (entry.state == ItemReturnRecord.State.CONFLICT) { continue; }
            var result = claim(player, entry.id); if (!result.confirmed() || --remaining == 0) { break; }
        }
    }
    public void tick() {
        if (!healthy || !worldHealthy.getAsBoolean() || server.getTickCount() % 5 != 0) { return; }
        int remaining = 2;
        for (var entry : entries.values()) {
            if (entry.state == ItemReturnRecord.State.CONFIRMED || entry.state == ItemReturnRecord.State.CONFLICT || retryAfter.getOrDefault(entry.id, 0L) > server.getTickCount()) { continue; }
            var player = server.getPlayerList().getPlayer(entry.recipient); if (player == null) { continue; }
            UUID lock = AssetGuard.owner(server, entry.recipient); if (lock != null && !lock.equals(entry.id)) { continue; }
            retryAfter.put(entry.id, (long) server.getTickCount() + 100); claim(player, entry.id); if (--remaining == 0) { break; }
        }
        if (server.getTickCount() % 100 == 0) {
            for (var player : server.getPlayerList().getPlayers()) {
                int count = deliveredNotices.getOrDefault(player.getUUID(), 0);
                if (count > 0) { player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("saodg.item_return.applied_count", count)); deliveredNotices.remove(player.getUUID()); }
            }
        }
    }
    private void assertThread() { if (!server.isSameThread()) { throw new IllegalStateException("item return must run on server thread"); } }
}
