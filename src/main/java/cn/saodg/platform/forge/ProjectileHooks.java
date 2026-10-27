package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.WeakHashMap;

/** Native ticking/pickup bridge. Unknown projectiles in a dungeon stay intact while authority is unavailable. */
public final class ProjectileHooks {
    private static final Set<Projectile> WARNED = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    public static void ownerAssigned(Projectile projectile, Entity parent) {
        if (!(projectile.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return; }
        var service = InstanceService.find(level.getServer()); if (service == null) { return; }
        try { service.projectiles().ownerAssigned(projectile, parent); }
        catch (RuntimeException error) { if (WARNED.add(projectile)) { Saodg.LOGGER.warn("SAODG projectile owner observation unavailable", error); } }
    }
    public static boolean hold(Projectile projectile) {
        if (!(projectile.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        var service = InstanceService.find(level.getServer());
        try {
            if (service != null && service.projectiles().tracked(projectile)) { return service.projectiles().holdNativeTick(projectile); }
            if (!level.dimension().equals(InstanceServiceDimension.KEY)) { return false; }
        } catch (RuntimeException error) { if (WARNED.add(projectile)) { Saodg.LOGGER.warn("SAODG projectile kept inert: {}", projectile.getUUID(), error); } }
        projectile.setDeltaMovement(Vec3.ZERO); projectile.setNoGravity(true);
        if (projectile instanceof AbstractArrow arrow) { arrow.setNoPhysics(true); } return true;
    }
    public static boolean pickup(AbstractArrow arrow, Player player) {
        if (!(player instanceof ServerPlayer serverPlayer) || !serverPlayer.server.isSameThread()) { return true; }
        var service = InstanceService.find(serverPlayer.server);
        try { return service == null ? !arrow.level().dimension().equals(InstanceServiceDimension.KEY) : service.projectiles().canPickUp(arrow, serverPlayer); }
        catch (RuntimeException error) { if (WARNED.add(arrow)) { Saodg.LOGGER.warn("SAODG projectile pickup pending: {}", arrow.getUUID(), error); } return false; }
    }
    private ProjectileHooks() {}
}
