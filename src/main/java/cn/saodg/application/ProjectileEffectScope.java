package cn.saodg.application;

import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;

/** A native hit callback may name the shooter, while its permission still belongs to the actual fired projectile. */
public final class ProjectileEffectScope {
    private record Frame(Entity proxy, Projectile projectile, Vec3 center, double radius) {}
    private static final ThreadLocal<Deque<Frame>> FRAMES = ThreadLocal.withInitial(ArrayDeque::new);
    public static Entity source(Entity source) { var frame = FRAMES.get().peek(); return source != null && frame != null && frame.proxy() == source ? frame.projectile() : source; }
    public static ServerLevel world(ServerPlayer source) {
        var actual = source(source); return actual.level() instanceof ServerLevel level ? level : source.serverLevel();
    }
    public static Boolean permission(Entity source, Entity target) {
        var frame = FRAMES.get().peek();
        if (source == null || frame == null || source != frame.proxy() && source != frame.projectile()) { return null; }
        if (!(frame.projectile().level() instanceof ServerLevel level)) { return false; }
        var service = InstanceService.find(level.getServer());
        return service != null && target != null && frame.center().distanceToSqr(target.position()) <= frame.radius() * frame.radius()
                && service.projectiles().canAffectAt(frame.projectile(), target, frame.center());
    }
    public static void hit(ServerPlayer proxy, Projectile projectile, Entity target, Runnable nativeCall) {
        if (!(projectile.level() instanceof ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer());
        boolean scoped = level.dimension().equals(InstanceServiceDimension.KEY) || service != null && service.projectiles().scoped(projectile);
        if (!scoped) { nativeCall.run(); return; }
        if (service == null || !level.getServer().isSameThread() || proxy.server != level.getServer() || target == null
                || !proxy.getUUID().equals(service.projectiles().playerOwner(projectile)) || !service.projectiles().canHit(projectile, target)
                || projectile.getOwner() != proxy && level.getServer().getPlayerList().getPlayer(proxy.getUUID()) != proxy) { return; }
        var frames = FRAMES.get(); if (frames.size() >= 32) { throw new IllegalStateException("saodg.skill.projectile_depth"); }
        frames.push(new Frame(proxy, projectile, target.position(), 64));
        try { nativeCall.run(); } finally { frames.pop(); if (frames.isEmpty()) { FRAMES.remove(); } }
    }
    public static boolean damage(Projectile projectile, Entity target, Vec3 center, DamageSource damage, float amount) {
        if (!(projectile.level() instanceof ServerLevel level)) { return false; }
        var service = InstanceService.find(level.getServer());
        if (!level.dimension().equals(InstanceServiceDimension.KEY) && (service == null || !service.projectiles().scoped(projectile))) { return target.hurt(damage, amount); }
        if (service == null || !level.getServer().isSameThread() || !service.projectiles().canAffectAt(projectile, target, center)) { return false; }
        var frames = FRAMES.get(); if (frames.size() >= 32) { throw new IllegalStateException("saodg.skill.projectile_depth"); }
        frames.push(new Frame(damage.getEntity(), projectile, center, 256));
        try { return target.hurt(damage, amount); } finally { frames.pop(); if (frames.isEmpty()) { FRAMES.remove(); } }
    }
    private ProjectileEffectScope() {}
}
