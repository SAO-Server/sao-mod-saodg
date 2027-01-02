package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.SkillAreaPolicy;
import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Each accepted energy payment creates an action generation; old callbacks cannot finish a newer action. */
public final class SaoEpicHooks {
    private static final String EPIC = "cn.blockforge.generated.mod1cab0b39.EpicACGWeaponSkills";
    private static final class Epoch {
        final boolean legacyOutside;
        final UUID run;
        Epoch(boolean legacyOutside, UUID run) { this.legacyOutside = legacyOutside; this.run = run; }
    }
    private static final class Call {
        final ServerPlayer source;
        Epoch epoch;
        Call(ServerPlayer source, Epoch epoch) { this.source = source; this.epoch = epoch; }
    }
    private static final Map<MinecraftServer, Map<UUID, Epoch>> CURRENT = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Integer> PRUNED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<ArrayDeque<Call>> CALLS = ThreadLocal.withInitial(ArrayDeque::new);
    private static Map<UUID, Epoch> epochs(ServerPlayer source) { return CURRENT.computeIfAbsent(source.server, ignored -> new ConcurrentHashMap<>()); }
    private static CompoundTag data(ServerPlayer source) { return (CompoundTag) SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.PlayerData", "get", new Class<?>[] {Player.class}, source); }
    private static Call call(ServerPlayer source) { var call = CALLS.get().peek(); return call != null && call.source == source ? call : null; }
    private static boolean legacyOutside(ServerPlayer source) {
        if (InstanceServiceDimension.isDungeon(source.level().dimension()) || SaodgApi.isManaged(source)) { return false; }
        var root = source.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG) && !root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { return false; }
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { return false; }
        var own = persisted.getCompound("saodg"); if (own.contains("skill_origins") && !own.contains("skill_origins", Tag.TAG_COMPOUND)) { return false; }
        var origins = own.getCompound("skill_origins"); if (!origins.contains("epic")) { return true; }
        var marker = origins.getCompound("epic");
        return origins.contains("epic", Tag.TAG_COMPOUND) && marker.getInt("schema") == 1 && !marker.contains("run");
    }
    private static boolean live(ServerPlayer source, Epoch epoch) {
        if (epoch == null || !source.server.isSameThread() || source.server.getPlayerList().getPlayer(source.getUUID()) != source || !source.isAlive() || source.isSpectator()) { return false; }
        return epoch.legacyOutside ? legacyOutside(source) : SaoSkillHooks.followingQueuedAllowed(source, epoch, "epic");
    }
    public static boolean allowed(ServerPlayer source) {
        var call = call(source); var current = epochs(source).get(source.getUUID());
        return call == null ? current == null ? legacyOutside(source) : live(source, current) : call.epoch != null && current == call.epoch && live(source, call.epoch);
    }
    public static boolean accepted(ServerPlayer source) {
        var epoch = new Epoch(false, SaodgApi.runId(source)); if (!SaoSkillHooks.queued(source, epoch, "epic")) { return false; }
        var previous = epochs(source).put(source.getUUID(), epoch); if (previous != null) { SaoSkillHooks.removed(source.server, previous); }
        var call = call(source); if (call != null) { call.epoch = epoch; }
        SaoSkillHooks.started(source, "epic"); return true;
    }
    private static void remove(ServerPlayer source, Epoch epoch) {
        if (epoch != null && epochs(source).remove(source.getUUID(), epoch)) { SaoSkillHooks.removed(source.server, epoch); }
    }
    private static void invoke(ServerPlayer source, String method, Epoch epoch) {
        var calls = CALLS.get(); if (calls.size() >= 32) { throw new IllegalStateException("saodg.skill.epic_depth"); }
        var call = new Call(source, epoch); calls.push(call);
        try { AssetGuard.runAutomatic(source, () -> SaoAreaHooks.invokeNative(EPIC, method, new Class<?>[] {ServerPlayer.class}, source)); }
        finally {
            calls.pop(); if (calls.isEmpty()) { CALLS.remove(); }
            if (data(source).getInt("acgSkillActive") == 0) { remove(source, call.epoch); }
            SaoSkillHooks.prune(source.server, "epic", epochs(source).values());
        }
    }
    public static void cast(ServerPlayer source) { invoke(source, "cast", null); }
    public static void tick(ServerPlayer source) {
        // Preserve the exact native age, cooldown and pending finish until the asset owner releases its lock.
        if (AssetGuard.frozen(source)) { return; }
        prune(source.server);
        var data = data(source); var epoch = epochs(source).get(source.getUUID());
        if (data.getInt("acgSkillActive") > 0 && epoch == null && legacyOutside(source)) { epoch = new Epoch(true, null); epochs(source).put(source.getUUID(), epoch); }
        if (data.getInt("acgSkillActive") > 0 && !live(source, epoch)) { SaoAreaHooks.invokeNative(EPIC, "clear", new Class<?>[] {CompoundTag.class}, data); remove(source, epoch); epoch = null; }
        invoke(source, "tick", epoch);
    }
    public static void area(ServerPlayer source, Runnable nativeCall) {
        if (!allowed(source)) { return; }
        SkillAreaPolicy.nativeCall(source, () -> {
            SkillAreaPolicy.selectReleased(source, SkillAreaPolicy.captureReleased(source, source.position()), false); nativeCall.run();
        });
    }
    public static void arrow(ServerPlayer source, boolean charged) {
        if (!allowed(source)) { return; }
        SkillAreaPolicy.projectileFactory(source, () -> {
            boolean scoped = InstanceServiceDimension.isDungeon(source.level().dimension()) || SaodgApi.isManaged(source);
            var service = InstanceService.find(source.server);
            if (!scoped || service != null && service.projectiles().mayEmit(source, 1)) {
                SaoAreaHooks.invokeNative(EPIC, "fireSpecialArrow", new Class<?>[] {ServerPlayer.class, boolean.class}, source, charged);
            }
        });
    }
    public static void teleport(ServerPlayer source, double x, double y, double z) { area(source, () -> SaoSkillHooks.teleportReleased(source, x, y, z)); }
    public static boolean finish(ServerPlayer source) {
        if (allowed(source)) { return true; }
        var call = call(source); var current = epochs(source).get(source.getUUID());
        if (call == null || current == call.epoch) { SaoAreaHooks.invokeNative(EPIC, "clear", new Class<?>[] {CompoundTag.class}, data(source)); remove(source, current); }
        return false;
    }
    public static void completed(ServerPlayer source) { var call = call(source); remove(source, call == null ? epochs(source).get(source.getUUID()) : call.epoch); }
    public static void reset(Player player) { if (player instanceof ServerPlayer source) { remove(source, epochs(source).get(source.getUUID())); } }
    public static void loggedOut(ServerPlayer source) {
        var actual = source.server.getPlayerList().getPlayer(source.getUUID()); if (actual != null && actual != source) { return; }
        var epoch = epochs(source).get(source.getUUID()); var service = InstanceService.find(source.server); var run = epoch == null || service == null ? null : service.run(epoch.run);
        if (run != null && run.record.phase.isCombatTimed() && !run.record.eliminated.contains(source.getUUID())) { return; }
        remove(source, epochs(source).get(source.getUUID()));
    }
    private static void prune(MinecraftServer server) {
        if (java.util.Objects.equals(PRUNED.get(server), server.getTickCount())) { return; } PRUNED.put(server, server.getTickCount());
        var entries = CURRENT.get(server); if (entries == null) { return; } var service = InstanceService.find(server);
        entries.entrySet().removeIf(entry -> {
            var epoch = entry.getValue(); if (epoch.run == null) { return false; }
            var run = service == null ? null : service.run(epoch.run);
            boolean ended = run == null || !run.record.phase.isCombatTimed() || run.record.eliminated.contains(entry.getKey());
            if (ended) { SaoSkillHooks.removed(server, epoch); } return ended;
        });
    }
    public static void stopped(MinecraftServer server) { CURRENT.remove(server); PRUNED.remove(server); CALLS.remove(); }
    private SaoEpicHooks() {}
}
