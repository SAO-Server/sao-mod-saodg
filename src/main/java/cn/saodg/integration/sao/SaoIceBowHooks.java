package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.application.ProjectileEffectScope;
import cn.saodg.application.SkillAreaPolicy;
import cn.saodg.integration.sao.mixin.SaoIceCastAccess;
import cn.saodg.integration.sao.mixin.SaoIceTrailAccess;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.*;

/** Ice cast/trail records are transient native objects, not UUID-only effect authority. */
public final class SaoIceBowHooks {
    private static final String ICE = "cn.blockforge.generated.mod1cab0b39.IceBowArts";
    private record CastBirth(UUID player, UUID run, String dimension, Vec3 declared, SkillAreaPolicy.Anchor anchor) {}
    private record TrailBirth(UUID player, UUID run, String dimension, WeakReference<AbstractArrow> arrow) {}
    private static final Map<MinecraftServer, Map<Object, CastBirth>> CASTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Map<Object, TrailBirth>> TRAILS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Integer> PRUNED = Collections.synchronizedMap(new WeakHashMap<>());
    private static boolean scoped(ServerPlayer source) { return InstanceServiceDimension.isDungeon(source.level().dimension()) || SaodgApi.isManaged(source); }
    private static CastBirth castBirth(MinecraftServer server, Object record) { var entries = CASTS.get(server); return entries == null ? null : entries.get(record); }
    private static TrailBirth trailBirth(MinecraftServer server, Object record) { var entries = TRAILS.get(server); return entries == null ? null : entries.get(record); }
    public static boolean castAdded(ServerPlayer source, Object record) {
        if (!SaoSkillHooks.cast(source)) { return false; }
        if (!(record instanceof SaoIceCastAccess cast)) { return !scoped(source); }
        if (!cast.saodg$player().equals(source.getUUID())) { return false; }
        var entries = CASTS.computeIfAbsent(source.server, ignored -> Collections.synchronizedMap(new IdentityHashMap<>()));
        synchronized (entries) {
            if (entries.size() >= 4096) { return false; }
            var point = cast.saodg$origin();
            entries.put(record, new CastBirth(source.getUUID(), SaodgApi.runId(source), source.level().dimension().location().toString(), point, SkillAreaPolicy.captureContact(source, point))); return true;
        }
    }
    public static boolean castAllowed(ServerPlayer source, Object record) {
        var birth = castBirth(source.server, record);
        if (birth == null) { return !scoped(source) && !(record instanceof SaoIceCastAccess); }
        return source.server.getPlayerList().getPlayer(source.getUUID()) == source && birth.player().equals(source.getUUID())
                && birth.dimension().equals(source.level().dimension().location().toString()) && Objects.equals(birth.run(), SaodgApi.runId(source))
                && SaoSkillHooks.cast(source) && record instanceof SaoIceCastAccess cast && cast.saodg$player().equals(birth.player()) && cast.saodg$origin().equals(birth.declared());
    }
    public static void replaced(ServerPlayer source, Object previous, Object next, boolean trail) {
        if (trail) {
            var entries = TRAILS.get(source.server); if (entries == null) { return; }
            synchronized (entries) {
                var birth = entries.remove(previous);
                if (birth != null && next instanceof SaoIceTrailAccess value && value.saodg$owner().equals(birth.player()) && birth.arrow().get() != null
                        && value.saodg$arrow().equals(birth.arrow().get().getUUID())) { entries.put(next, birth); }
            }
        } else {
            var entries = CASTS.get(source.server); if (entries == null) { return; }
            synchronized (entries) {
                var birth = entries.remove(previous);
                if (birth != null && next instanceof SaoIceCastAccess value && value.saodg$player().equals(birth.player()) && value.saodg$origin().equals(birth.declared())) { entries.put(next, birth); }
            }
        }
    }
    public static void effect(ServerPlayer source, Object record, String method, Object... extra) {
        if (!castAllowed(source, record)) { return; }
        var birth = castBirth(source.server, record);
        SkillAreaPolicy.nativeCall(source, () -> {
            var anchor = method.equals("piercing") ? SkillAreaPolicy.capture(source, source.position()) : birth == null ? null : birth.anchor();
            SkillAreaPolicy.select(source, anchor);
            Class<?>[] types = new Class<?>[2 + extra.length]; Object[] args = new Object[2 + extra.length];
            types[0] = ServerPlayer.class; types[1] = record.getClass(); args[0] = source; args[1] = record;
            for (int index = 0; index < extra.length; index++) { types[index + 2] = extra[index] instanceof Boolean ? boolean.class : int.class; args[index + 2] = extra[index]; }
            SaoAreaHooks.invokeNative(ICE, method, types, args);
        });
    }
    /** The native timeline also calls area directly for its final and sustained bursts. */
    public static void area(ServerPlayer source, Object record, Vec3 center, double radius, float damage, int slow) {
        if (!castAllowed(source, record) || !(record instanceof SaoIceCastAccess cast) || !cast.saodg$origin().equals(center)) { return; }
        var birth = castBirth(source.server, record);
        SkillAreaPolicy.nativeCall(source, () -> {
            SkillAreaPolicy.select(source, birth == null ? null : birth.anchor());
            SkillAreaPolicy.query(source, center, radius);
            SaoAreaHooks.invokeNative(ICE, "area", new Class<?>[] {ServerPlayer.class, Vec3.class, double.class, float.class, int.class}, source, center, radius, damage, slow);
        });
    }
    public static boolean trailAdded(ServerPlayer source, AbstractArrow arrow, Object record) {
        if (!(record instanceof SaoIceTrailAccess trail)) { return !scoped(source); }
        if (!trail.saodg$owner().equals(source.getUUID()) || !trail.saodg$arrow().equals(arrow.getUUID())
                || arrow.getOwner() != source || !SaoSkillHooks.cast(source)) { return false; }
        var entries = TRAILS.computeIfAbsent(source.server, ignored -> Collections.synchronizedMap(new IdentityHashMap<>()));
        synchronized (entries) {
            if (entries.size() >= 4096) { return false; }
            entries.put(record, new TrailBirth(source.getUUID(), SaodgApi.runId(source), source.level().dimension().location().toString(), new WeakReference<>(arrow))); return true;
        }
    }
    public static boolean trailAllowed(ServerPlayer source, Object record) {
        var birth = trailBirth(source.server, record);
        if (birth == null) { return !scoped(source) && !(record instanceof SaoIceTrailAccess); }
        var arrow = birth.arrow().get();
        if (arrow == null || arrow.isRemoved() || arrow.level() != source.level() || source.serverLevel().getEntity(arrow.getUUID()) != arrow
                || !birth.player().equals(source.getUUID()) || !birth.dimension().equals(source.level().dimension().location().toString()) || !Objects.equals(birth.run(), SaodgApi.runId(source))) { return false; }
        if (birth.run() == null) { return !scoped(source); }
        var service = InstanceService.find(source.server); var run = service == null ? null : service.run(birth.run());
        return run != null && birth.run().equals(service.projectiles().runId(arrow)) && service.projectiles().legalPosition(run, arrow);
    }
    public static void arrowHit(ServerPlayer source, LivingEntity target, AbstractArrow arrow) {
        if (arrow == null) { if (!scoped(source) && SaodgApi.canHarm(source, target)) { SaoAreaHooks.invokeNative(ICE, "arrowHit", new Class<?>[] {ServerPlayer.class, LivingEntity.class, AbstractArrow.class}, source, target, null); } return; }
        ProjectileEffectScope.hit(source, arrow, target, () -> SaoAreaHooks.invokeNative(ICE, "arrowHit", new Class<?>[] {ServerPlayer.class, LivingEntity.class, AbstractArrow.class}, source, target, arrow));
    }
    public static void prune(MinecraftServer server, Collection<?> casts, Map<UUID, ? extends Collection<?>> trails) {
        if (Objects.equals(PRUNED.get(server), server.getTickCount())) { return; } PRUNED.put(server, server.getTickCount());
        var service = InstanceService.find(server); var castEntries = CASTS.get(server); var trailEntries = TRAILS.get(server);
        casts.removeIf(record -> {
            var birth = castEntries == null ? null : castEntries.get(record);
            return birth != null && stale(service, birth.run(), birth.player());
        });
        trails.values().forEach(list -> list.removeIf(record -> {
            var birth = trailEntries == null ? null : trailEntries.get(record);
            return birth != null && stale(service, birth.run(), birth.player());
        }));
        trails.values().removeIf(Collection::isEmpty);
        Set<Object> live = Collections.newSetFromMap(new IdentityHashMap<>()); live.addAll(casts);
        if (castEntries != null) { synchronized (castEntries) { castEntries.keySet().removeIf(record -> !live.contains(record)); } }
        live.clear(); trails.values().forEach(live::addAll);
        if (trailEntries != null) { synchronized (trailEntries) { trailEntries.keySet().removeIf(record -> !live.contains(record)); } }
    }
    private static boolean stale(InstanceService service, UUID runId, UUID player) {
        if (runId == null) { return false; } var run = service == null ? null : service.run(runId);
        return run == null || !run.record.phase.isCombatTimed() || run.record.eliminated.contains(player);
    }
    public static void stopped(MinecraftServer server) {
        CASTS.remove(server); TRAILS.remove(server); PRUNED.remove(server);
        if (SaoHookStatus.binary(ICE).startsWith("BINARY_MATCH")) {
            try { SaoAreaHooks.invokeNative(ICE, "clear", new Class<?>[0]); }
            catch (RuntimeException | LinkageError error) { cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG native ice transient cleanup unconfirmed", error); }
        }
    }
    private SaoIceBowHooks() {}
}
