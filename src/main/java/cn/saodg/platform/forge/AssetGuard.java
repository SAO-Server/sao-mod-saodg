package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Server-scoped transaction leases; read by packet and pre-drop hooks before mutation. */
public final class AssetGuard {
    private static final Map<MinecraftServer, Map<UUID, UUID>> LOCKS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<IdentityHashMap<ServerPlayer, Integer>> WRITERS = ThreadLocal.withInitial(IdentityHashMap::new);

    /** A synchronous native writer must finish before a nested request can capture an asset baseline. */
    public static boolean writing(Player player) { return player instanceof ServerPlayer source && writing(source.server, source.getUUID()); }
    public static boolean writing(MinecraftServer server, UUID player) {
        return WRITERS.get().keySet().stream().anyMatch(source -> source.server == server && source.getUUID().equals(player));
    }

    /** Pause at the callback boundary; never interrupt a native write after it has started. */
    public static boolean runAutomatic(Player player, Runnable action) {
        if (!(player instanceof ServerPlayer source)) { action.run(); return true; }
        if (!source.server.isSameThread() || frozen(source)) { return false; }
        var writers = WRITERS.get(); int depth = writers.getOrDefault(source, 0);
        if (depth >= 32) { throw new IllegalStateException("saodg.reward.busy"); }
        writers.put(source, depth + 1);
        try { action.run(); return true; }
        finally {
            if (depth == 0) { writers.remove(source); } else { writers.put(source, depth); }
            if (writers.isEmpty()) { WRITERS.remove(); }
        }
    }

    public static void lock(MinecraftServer server, UUID player, UUID operation) {
        if (!server.isSameThread()) { throw new IllegalStateException("asset guard must run on server thread"); }
        if (writing(server, player)) { throw new IllegalStateException("saodg.reward.busy"); }
        UUID existing = LOCKS.computeIfAbsent(server, ignored -> new ConcurrentHashMap<>()).putIfAbsent(player, operation);
        if (existing != null && !existing.equals(operation)) { throw new IllegalStateException("player has an unconfirmed asset operation"); }
    }
    public static void unlock(MinecraftServer server, UUID player, UUID operation) {
        var leases = LOCKS.get(server); if (leases != null) { leases.remove(player, operation); }
    }
    public static UUID owner(MinecraftServer server, UUID player) { return LOCKS.getOrDefault(server, Map.of()).get(player); }
    public static boolean frozen(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) { return false; }
        var leases = LOCKS.get(serverPlayer.server);
        if (leases != null && leases.containsKey(player.getUUID())) { return true; }
        // If the journal cannot load, receipt owners must not move possibly unconfirmed assets.
        var root = player.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG) && !root.contains(Player.PERSISTED_NBT_TAG, net.minecraft.nbt.Tag.TAG_COMPOUND)) { return true; }
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", net.minecraft.nbt.Tag.TAG_COMPOUND)) { return true; }
        var service = InstanceService.find(serverPlayer.server); var data = persisted.getCompound("saodg");
        boolean itemReceipts = data.contains("item_return_receipts") && (!data.contains("item_return_receipts", net.minecraft.nbt.Tag.TAG_COMPOUND) || !data.getCompound("item_return_receipts").isEmpty());
        boolean xpReceipts = data.contains("native_xp_receipts") && (!data.contains("native_xp_receipts", net.minecraft.nbt.Tag.TAG_COMPOUND) || !data.getCompound("native_xp_receipts").isEmpty());
        if (service == null) { return data.contains("reward_receipts") || itemReceipts || xpReceipts; }
        return !service.itemReturnsAvailable() && itemReceipts
                || service.itemReturns() != null && service.itemReturns().receiptConflict(player.getUUID())
                || !service.nativeExperienceAvailable() && xpReceipts
                || service.nativeExperience() != null && service.nativeExperience().receiptConflict(player.getUUID());
    }
    public static boolean denyDrop(Player player) {
        return player instanceof ServerPlayer && (frozen(player) || InstanceServiceDimension.isDungeon(player.level().dimension()));
    }
    public static boolean denyContainer(Player player, int slot, ClickType type) {
        return frozen(player) || (denyDrop(player) && (type == ClickType.THROW || slot == -999));
    }
    public static void stopped(MinecraftServer server) { LOCKS.remove(server); WRITERS.remove(); }
    private AssetGuard() {}
}
