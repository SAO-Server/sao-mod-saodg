package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.ProjectileLease;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.lang.ref.WeakReference;
import java.util.*;

/** Commit native ammunition consumption before a recoverable projectile can authorize a return. */
public final class ProjectileDebits {
    public record Stamp(UUID group, long sequence, boolean gift) { public static Stamp unknown() { return new Stamp(null, 0, false); } }
    private record Key(UUID run, UUID player) {}
    private static final class Group {
        final UUID id = UUID.randomUUID(); final WeakReference<ServerPlayer> player; final UUID run, playerId;
        long next, prefix, saved; boolean needsProof; final Set<Long> completed = new HashSet<>();
        Group(ServerPlayer player, UUID run) { this.player = new WeakReference<>(player); this.run = run; this.playerId = player.getUUID(); }
    }
    private record Call(InstanceService service, Group group, long sequence, boolean noop, long tick) {}
    private static final Map<MinecraftServer, Map<Key, Group>> GROUPS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Deque<Call>> CALLS = ThreadLocal.withInitial(ArrayDeque::new);
    private static CompoundTag data(ServerPlayer player) {
        var root = player.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG) && !root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.item_return.conflict"); }
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.item_return.conflict"); }
        var data = persisted.getCompound("saodg");
        if (data.contains("projectile_debits") && !data.contains("projectile_debits", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.item_return.conflict"); }
        return data;
    }
    public static boolean before(ItemStack weapon, Level world, LivingEntity shooter) {
        if (!(world instanceof ServerLevel level) || !level.getServer().isSameThread() || !InstanceServiceDimension.isDungeon(world.dimension()) || !(shooter instanceof ServerPlayer player)) {
            long tick = world instanceof ServerLevel serverLevel ? serverLevel.getServer().getTickCount() : 0;
            CALLS.get().push(new Call(null, null, 0, true, tick)); return true;
        }
        var service = InstanceService.find(level.getServer());
        if (service == null || !service.projectiles().mayFire(player, 3) || !RangedUsePolicy.ranged(weapon) || !RangedUsePolicy.ammunition(player, weapon)) { return false; }
        try {
            var current = data(player).copy(); var markers = current.getCompound("projectile_debits").copy();
            Set<UUID> liveRuns = new HashSet<>(); service.runs().forEach(run -> liveRuns.add(run.record.id));
            for (String id : new ArrayList<>(markers.getAllKeys())) {
                UUID.fromString(id); if (!markers.contains(id, Tag.TAG_COMPOUND) || !markers.getCompound(id).hasUUID("run")) { throw new IllegalStateException("saodg.item_return.conflict"); }
                if (!liveRuns.contains(markers.getCompound(id).getUUID("run"))) { markers.remove(id); }
            }
            current.put("projectile_debits", markers); var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
            persisted.put("saodg", current); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
            var key = new Key(service.ownerOf(player), player.getUUID()); var states = GROUPS.computeIfAbsent(player.server, ignored -> new java.util.concurrent.ConcurrentHashMap<>());
            Group group = states.get(key);
            if (group == null || group.player.get() != player) {
                if (markers.getAllKeys().size() >= 4096) { return false; }
                group = new Group(player, key.run()); states.put(key, group);
            }
            long sequence = Math.incrementExact(group.next); group.next = sequence; CALLS.get().push(new Call(service, group, sequence, false, player.server.getTickCount())); return true;
        } catch (RuntimeException error) { Saodg.LOGGER.warn("SAODG native shot debit context unavailable", error); return false; }
    }
    public static Stamp current(ServerPlayer player, UUID run) {
        Call call = CALLS.get().peek();
        return call == null || call.noop || call.group.player.get() != player || !call.group.run.equals(run) ? Stamp.unknown() : new Stamp(call.group.id, call.sequence, false);
    }
    public static void enlist(ProjectileLease lease) {
        Call call = CALLS.get().peek();
        if (call != null && !call.noop && call.group.id.equals(lease.debitGroup) && call.sequence == lease.debitSequence) { call.group.needsProof = true; }
    }
    public static void after() {
        var stack = CALLS.get(); if (stack.isEmpty()) { return; } Call call = stack.pop();
        if (call.noop) { return; }
        Group group = call.group; group.completed.add(call.sequence);
        while (group.completed.remove(group.prefix + 1)) { group.prefix++; }
        try { flush(call.service, group); } catch (Exception error) { Saodg.LOGGER.warn("SAODG native shot consumption remains unconfirmed", error); }
    }
    private static void flush(InstanceService service, Group group) throws Exception {
        var player = group.player.get();
        if (player == null || !service.healthy() || !group.needsProof || group.prefix <= group.saved || AssetGuard.owner(player.server, player.getUUID()) != null
                || player.server.getPlayerList().getPlayer(player.getUUID()) != player) { return; }
        var current = data(player).copy(); var markers = current.getCompound("projectile_debits").copy();
        CompoundTag marker = new CompoundTag(); marker.putUUID("run", group.run); marker.putLong("sequence", group.prefix);
        String inventory = NativeItemReturnPort.inventoryHash(player); marker.putString("inventory", inventory); markers.put(group.id.toString(), marker); current.put("projectile_debits", markers);
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG); persisted.put("saodg", current); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        var files = PlayerSaveBarrier.singlePlayerFiles(player.server); files.save(player); var disk = files.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())
                || !inventory.equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))
                || !marker.equals(disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").getCompound("projectile_debits").getCompound(group.id.toString()))) { return; }
        service.projectiles().confirmDebits(group.run, group.id, group.prefix); group.saved = group.prefix; group.needsProof = group.prefix < group.next;
    }
    public static void tick(InstanceService service, MinecraftServer server) {
        var calls = CALLS.get();
        if (!calls.isEmpty() && calls.stream().anyMatch(call -> call.tick < server.getTickCount())) {
            var states = GROUPS.get(server);
            if (states != null) { calls.forEach(call -> { if (!call.noop) { states.remove(new Key(call.group.run, call.group.playerId), call.group); } }); }
            calls.clear();
        }
        if (server.getTickCount() % 20 != 0 || !calls.isEmpty()) { return; }
        int count = 2;
        for (var group : GROUPS.getOrDefault(server, Map.of()).values()) {
            if (!group.needsProof) { continue; }
            try { flush(service, group); } catch (Exception error) { Saodg.LOGGER.debug("SAODG shot debit retry pending", error); }
            if (--count == 0) { break; }
        }
    }
    public static boolean proves(InstanceService service, MinecraftServer server, UUID run, ProjectileLease lease) throws Exception {
        if (lease.serverGift) { return true; }
        if (lease.player == null || lease.debitGroup == null || lease.debitSequence <= 0) { return false; }
        var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(lease.player);
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(lease.player)) { return false; }
        var marker = disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").getCompound("projectile_debits").getCompound(lease.debitGroup.toString());
        if (!marker.hasUUID("run") || !marker.getUUID("run").equals(run) || !marker.contains("sequence", Tag.TAG_LONG) || marker.getLong("sequence") < lease.debitSequence
                || !cn.saodg.infrastructure.persistence.ItemReturnRecord.hash(marker.getString("inventory"))) { return false; }
        if (!lease.debitConfirmed) {
            if (!marker.getString("inventory").equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))) { return false; }
            service.projectiles().confirmDebits(run, lease.debitGroup, marker.getLong("sequence"));
        }
        return true;
    }
    public static void closed(MinecraftServer server, UUID run) { var states = GROUPS.get(server); if (states != null) { states.entrySet().removeIf(entry -> entry.getKey().run().equals(run)); } }
    public static void stopped(MinecraftServer server) { GROUPS.remove(server); CALLS.remove(); }
    private ProjectileDebits() {}
}
