package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.application.SkillMovementPolicy;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Instance-specific effect gates. Native professions remain the owners of costs, cooldowns and social selection. */
public final class SaoSkillHooks {
    private record Origin(UUID run, String dimension) {}
    private record Queued(UUID caster, Origin origin, String family, Vec3 point, cn.saodg.application.SkillAreaPolicy.Anchor anchor) {}
    private static final Map<MinecraftServer, Map<String, Map<UUID, Origin>>> ACTIVE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Map<Object, Queued>> QUEUES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Set<String>> OBSERVED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Map<UUID, Integer>> MOVEMENT_NOTICE = Collections.synchronizedMap(new WeakHashMap<>());
    private record TargetTag(UUID actor, java.lang.ref.WeakReference<LivingEntity> target) {}
    private static final class TagBatch {
        int tick; final IdentityHashMap<CompoundTag, TargetTag> targets = new IdentityHashMap<>();
        TagBatch(int tick) { this.tick = tick; }
    }
    private static final Map<MinecraftServer, TagBatch> TARGET_TAGS = Collections.synchronizedMap(new WeakHashMap<>());
    private static void observed(ServerPlayer player, String action) { OBSERVED.computeIfAbsent(player.server, ignored -> ConcurrentHashMap.newKeySet()).add(action); }
    public static String health(MinecraftServer server) {
        var seen = OBSERVED.get(server);
        return seen == null || seen.isEmpty() ? "UNOBSERVED" : "OBSERVED_UNVERIFIED:" + new TreeSet<>(seen);
    }
    private static boolean scoped(Entity entity) { return InstanceServiceDimension.isDungeon(entity.level().dimension()) || SaodgApi.isManaged(entity); }
    private static Origin origin(ServerPlayer player) { return new Origin(SaodgApi.runId(player), player.level().dimension().location().toString()); }
    private static boolean same(Origin origin, ServerPlayer player) {
        if (AssetGuard.frozen(player)) { return false; }
        if (!Objects.equals(origin.run(), SaodgApi.runId(player)) || !origin.dimension().equals(player.level().dimension().location().toString())) { return false; }
        return origin.run() == null ? !scoped(player) : SaodgApi.canCast(player);
    }
    public static boolean cast(ServerPlayer player) { return player.server.isSameThread() && player.server.getPlayerList().getPlayer(player.getUUID()) == player && !AssetGuard.frozen(player) && SaodgApi.canCast(player); }
    public static void started(ServerPlayer player, String family) {
        if (!player.server.isSameThread()) { return; }
        observed(player, family);
        var value = origin(player); ACTIVE.computeIfAbsent(player.server, ignored -> new ConcurrentHashMap<>()).computeIfAbsent(family, ignored -> new ConcurrentHashMap<>()).put(player.getUUID(), value);
        var root = player.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG) && !root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { return; }
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { return; }
        var data = persisted.getCompound("saodg"); if (data.contains("skill_origins") && !data.contains("skill_origins", Tag.TAG_COMPOUND)) { return; }
        var marker = new CompoundTag(); marker.putInt("schema", 1); marker.putString("dimension", value.dimension()); if (value.run() != null) { marker.putUUID("run", value.run()); }
        var origins = data.getCompound("skill_origins").copy(); origins.put(family, marker); data.put("skill_origins", origins); persisted.put("saodg", data); root.put(Player.PERSISTED_NBT_TAG, persisted);
    }
    public static boolean active(ServerPlayer player, String family) {
        if (AssetGuard.frozen(player)) { return false; }
        var value = ACTIVE.getOrDefault(player.server, Map.of()).getOrDefault(family, Map.of()).get(player.getUUID());
        if (value == null) {
            var data = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
            if (data.contains("skill_origins") && !data.contains("skill_origins", Tag.TAG_COMPOUND)) { return false; }
            var origins = data.getCompound("skill_origins");
            if (origins.contains(family)) {
                if (!origins.contains(family, Tag.TAG_COMPOUND)) { return false; }
                var marker = origins.getCompound(family);
                if (marker.getInt("schema") != 1 || marker.getString("dimension").isEmpty() || marker.contains("run") && !marker.hasUUID("run")) { return false; }
                value = new Origin(marker.hasUUID("run") ? marker.getUUID("run") : null, marker.getString("dimension"));
            }
        }
        return value == null ? !scoped(player) : same(value, player);
    }
    public static boolean queued(ServerPlayer player, Object record, String family) {
        return queuedAt(player, record, family, null);
    }
    private static Queued queuedEntry(MinecraftServer server, Object record) {
        var entries = QUEUES.get(server);
        return entries == null ? null : entries.get(record);
    }
    public static boolean queuedAt(ServerPlayer player, Object record, String family, Vec3 point) {
        if (!cast(player)) { return false; }
        var entries = QUEUES.computeIfAbsent(player.server, ignored -> Collections.synchronizedMap(new IdentityHashMap<>()));
        synchronized (entries) {
            if (entries.size() >= 4096) { return !scoped(player); }
            entries.put(record, new Queued(player.getUUID(), origin(player), family, point, point == null ? null : cn.saodg.application.SkillAreaPolicy.captureContact(player, point))); return true;
        }
    }
    public static void replaced(MinecraftServer server, Object previous, Object next) {
        var entries = QUEUES.get(server); if (entries == null) { return; }
        synchronized (entries) {
            var origin = entries.remove(previous); if (origin != null) { entries.put(next, origin); }
        }
    }
    public static void removed(MinecraftServer server, Object record) { var entries = QUEUES.get(server); if (entries != null) { entries.remove(record); } }
    public static boolean queuedAllowed(MinecraftServer server, Object record, ServerPlayer fallback) {
        var entry = queuedEntry(server, record);
        var player = entry == null ? fallback : server.getPlayerList().getPlayer(entry.caster());
        boolean knownRecord = record instanceof cn.saodg.integration.sao.mixin.SaoFireShotAccess || record instanceof cn.saodg.integration.sao.mixin.SaoTotemAccess;
        return player != null && (entry == null ? !scoped(player) && !knownRecord : player.server.isSameThread()
                && player.server.getPlayerList().getPlayer(player.getUUID()) == player && player.isAlive() && !player.isSpectator()
                && Objects.equals(entry.origin().run(), SaodgApi.runId(player)) && entry.origin().dimension().equals(player.level().dimension().location().toString())
                && (entry.origin().run() == null ? !scoped(player) : entry.anchor() != null && cn.saodg.application.SkillAreaPolicy.usableReleased(player, entry.anchor())));
    }
    public static void selectQueued(ServerPlayer player, Object record, Vec3 nativePoint, boolean supportTargets) {
        var entry = queuedEntry(player.server, record);
        var anchor = queuedPointAllowed(player, record, nativePoint) ? entry.anchor() : null;
        cn.saodg.application.SkillAreaPolicy.selectReleased(player, anchor, supportTargets);
    }
    public static boolean queuedPointAllowed(ServerPlayer player, Object record, Vec3 point) {
        var entry = queuedEntry(player.server, record);
        return entry != null && entry.caster().equals(player.getUUID()) && queuedAllowed(player.server, record, player)
                && entry.point() != null && entry.point().distanceToSqr(point) < .000001;
    }
    public static boolean queuedOwnerAllowed(ServerPlayer player, Object record) {
        var entry = queuedEntry(player.server, record);
        return entry != null && entry.caster().equals(player.getUUID()) && queuedAllowed(player.server, record, player);
    }
    public static boolean followingQueuedAllowed(ServerPlayer player, Object record) {
        return followingQueuedAllowed(player, record, "guardian");
    }
    public static boolean followingQueuedAllowed(ServerPlayer player, Object record, String family) {
        var entry = queuedEntry(player.server, record);
        if (entry == null || !entry.family().equals(family) || !entry.caster().equals(player.getUUID()) || entry.point() != null || !player.server.isSameThread()
                || player.server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive() || player.isSpectator()) { return false; }
        if (!Objects.equals(entry.origin().run(), SaodgApi.runId(player))) { return false; }
        return entry.origin().run() == null ? !scoped(player) : entry.origin().dimension().equals(player.level().dimension().location().toString())
                && cn.saodg.application.SkillAreaPolicy.captureReleased(player, player.position()) != null;
    }
    public static boolean queueCapacity(MinecraftServer server) { var entries = QUEUES.get(server); return entries == null || entries.size() < 4096; }
    public static void prune(MinecraftServer server, String family, Collection<?> live) {
        var entries = QUEUES.get(server); if (entries == null) { return; }
        Set<Object> retained = Collections.newSetFromMap(new IdentityHashMap<>()); retained.addAll(live);
        synchronized (entries) {
            entries.entrySet().removeIf(entry -> entry.getValue().family().equals(family) && !retained.contains(entry.getKey()));
        }
    }
    private static boolean self(ServerPlayer player) {
        if (!cn.saodg.application.SkillAreaPolicy.permitsNewAction(player)) { return false; }
        var actual = cn.saodg.application.ProjectileEffectScope.source(player);
        if (actual != player && !SaodgApi.sameInstance(actual, player)) { return false; }
        if (!scoped(player)) { return true; }
        var service = InstanceService.find(player.server); var run = service == null ? null : service.run(SaodgApi.runId(player));
        return run != null && service.healthy() && run.record.phase.isCombatTimed() && player.isAlive() && service.encounters().legalPosition(run, player);
    }
    public static boolean support(ServerPlayer source, LivingEntity target) { observed(source, "support"); return source == target ? self(source) : SaodgApi.canSupport(source, target); }
    public static boolean effect(ServerPlayer source, LivingEntity target, MobEffectInstance effect) { observed(source, "effect"); return source == target ? self(source) : effect.getEffect().isBeneficial() ? SaodgApi.canSupport(source, target) : SaodgApi.canHarm(source, target); }
    public static boolean movement(ServerPlayer source, LivingEntity target, Vec3 velocity) {
        observed(source, "movement");
        boolean permitted = source == target ? self(source) : SaodgApi.canHarm(source, target) || SaodgApi.canSupport(source, target);
        return permitted && SkillMovementPolicy.allows(target, target.position().add(velocity), false);
    }
    /** Bind only at the native effect write, never from a later owner UUID lookup. */
    public static boolean bindEffect(ServerPlayer source, LivingEntity target, String family) {
        var actual = cn.saodg.application.ProjectileEffectScope.source(source);
        if (actual == source && !cast(source) && !Boolean.TRUE.equals(cn.saodg.application.SkillAreaPolicy.permission(source, target)) || !SaodgApi.canHarm(actual, target)) { return false; }
        var data = target.getPersistentData();
        if (data.contains("saodg_skill_effects") && !data.contains("saodg_skill_effects", Tag.TAG_COMPOUND)) { return false; }
        var effects = data.getCompound("saodg_skill_effects"); var marker = new CompoundTag();
        var service = actual.level() instanceof net.minecraft.server.level.ServerLevel level ? InstanceService.find(level.getServer()) : null;
        var caster = actual == source ? source.getUUID() : service == null ? null : service.contributingPlayer(actual);
        if (caster == null) { return false; }
        marker.putInt("schema", 1); marker.putUUID("caster", caster);
        marker.putString("dimension", actual.level().dimension().location().toString());
        var run = SaodgApi.runId(actual); if (run != null) { marker.putUUID("run", run); }
        effects.put(family, marker); data.put("saodg_skill_effects", effects); return true;
    }
    /** Native loops expose the exact recipient here; a later NBT write must match this same object and tick. */
    public static CompoundTag targetTag(ServerPlayer source, LivingEntity target) {
        var data = target.getPersistentData();
        if (!SaodgApi.canHarm(source, target)) { return data.copy(); }
        var batch = TARGET_TAGS.computeIfAbsent(source.server, ignored -> new TagBatch(source.server.getTickCount()));
        synchronized (batch) {
            if (batch.tick != source.server.getTickCount()) { batch.targets.clear(); batch.tick = source.server.getTickCount(); }
            if (batch.targets.size() >= 4096 && !batch.targets.containsKey(data)) { return data.copy(); }
            batch.targets.put(data, new TargetTag(source.getUUID(), new java.lang.ref.WeakReference<>(target))); return data;
        }
    }
    public static boolean bindTargetTag(ServerPlayer source, CompoundTag data, String family) {
        var batch = TARGET_TAGS.get(source.server);
        TargetTag proof;
        if (batch == null) { proof = null; }
        else { synchronized (batch) { proof = batch.tick != source.server.getTickCount() ? null : batch.targets.get(data); } }
        var target = proof == null ? null : proof.target().get();
        return target != null && proof.actor().equals(source.getUUID()) && target.getPersistentData() == data && bindEffect(source, target, family);
    }
    public static boolean boundTargetTag(ServerPlayer source, CompoundTag data, String family) {
        var batch = TARGET_TAGS.get(source.server);
        TargetTag proof;
        if (batch == null) { proof = null; }
        else { synchronized (batch) { proof = batch.tick != source.server.getTickCount() ? null : batch.targets.get(data); } }
        var target = proof == null ? null : proof.target().get();
        return target == null ? !scoped(source) : proof.actor().equals(source.getUUID()) && target.getPersistentData() == data && boundEffect(target, family);
    }
    public static boolean boundEffect(LivingEntity target, String family) {
        var data = target.getPersistentData();
        if (!data.contains("saodg_skill_effects")) { return !scoped(target); }
        if (!data.contains("saodg_skill_effects", Tag.TAG_COMPOUND)) { return false; }
        var effects = data.getCompound("saodg_skill_effects");
        if (!effects.contains(family)) { return !scoped(target); }
        if (!effects.contains(family, Tag.TAG_COMPOUND)) { return false; }
        var marker = effects.getCompound(family);
        if (marker.getInt("schema") != 1 || !marker.hasUUID("caster") || marker.contains("run") && !marker.hasUUID("run")
                || !marker.getString("dimension").equals(target.level().dimension().location().toString())) { return false; }
        UUID runId = marker.hasUUID("run") ? marker.getUUID("run") : null;
        if (!Objects.equals(runId, SaodgApi.runId(target))) { return false; }
        if (runId == null) { return !scoped(target); }
        if (!(target.level() instanceof net.minecraft.server.level.ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(runId);
        return run != null && service.healthy() && run.record.phase.isCombatTimed() && service.encounters().legalPosition(run, target);
    }
    public static boolean boundDamage(ServerPlayer source, LivingEntity target, String family) {
        if (!boundEffect(target, family) || !SaodgApi.canHarm(source, target)) { return false; }
        var effects = target.getPersistentData().getCompound("saodg_skill_effects");
        if (!effects.contains(family)) { return !scoped(source) && !scoped(target); }
        return effects.getCompound(family).getUUID("caster").equals(source.getUUID());
    }
    public static void teleport(ServerPlayer source, double x, double y, double z) {
        teleport(source, x, y, z, false);
    }
    public static void teleportReleased(ServerPlayer source, double x, double y, double z) { teleport(source, x, y, z, true); }
    private static void teleport(ServerPlayer source, double x, double y, double z, boolean released) {
        observed(source, "teleport");
        Vec3 destination = new Vec3(x, y, z);
        if (!(cast(source) || released && cn.saodg.application.SkillAreaPolicy.releasedAction(source)) || !SkillMovementPolicy.allows(source, destination, true)) {
            if (scoped(source)) {
                var notices = MOVEMENT_NOTICE.computeIfAbsent(source.server, ignored -> new ConcurrentHashMap<>()); int now = source.server.getTickCount();
                if (now - notices.getOrDefault(source.getUUID(), Integer.MIN_VALUE / 2) >= 40) { notices.put(source.getUUID(), now); source.sendSystemMessage(net.minecraft.network.chat.Component.translatable("saodg.skill.movement_blocked")); }
            }
            return;
        }
        source.teleportTo(x, y, z);
        if (source.position().distanceToSqr(destination) < .01) { SkillMovementPolicy.arrived(source); }
    }
    public static void stopped(MinecraftServer server) {
        ACTIVE.remove(server); QUEUES.remove(server); OBSERVED.remove(server); MOVEMENT_NOTICE.remove(server); TARGET_TAGS.remove(server);
        if (SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.Professions").startsWith("BINARY_MATCH")) {
            try { Class.forName("cn.blockforge.generated.mod1cab0b39.Professions", false, SaoSkillHooks.class.getClassLoader()).getMethod("clear").invoke(null); }
            catch (ReflectiveOperationException | LinkageError error) { cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG optional native Professions.clear unavailable on server stop", error); }
        }
    }
    private SaoSkillHooks() {}
}
