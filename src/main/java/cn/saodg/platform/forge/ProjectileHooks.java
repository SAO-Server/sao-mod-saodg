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
    private static final Set<Projectile> WARNED = java.util.Collections.newSetFromMap(java.util.Collections.synchronizedMap(new WeakHashMap<>()));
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
            if (service != null && service.itemReturns() != null && service.itemReturns().origin(projectile.getUUID()) != null) {
                if (projectile instanceof AbstractArrow arrow) { service.itemReturns().suppressDuplicate(arrow); }
                projectile.setDeltaMovement(Vec3.ZERO); projectile.setNoGravity(true); return true;
            }
            if (service != null && service.projectiles().tracked(projectile)) { return service.projectiles().holdNativeTick(projectile); }
            if (!InstanceServiceDimension.isDungeon(level.dimension())) { return false; }
        } catch (RuntimeException error) { if (WARNED.add(projectile)) { Saodg.LOGGER.warn("SAODG projectile kept inert: {}", projectile.getUUID(), error); } }
        projectile.setDeltaMovement(Vec3.ZERO); projectile.setNoGravity(true);
        if (projectile instanceof AbstractArrow arrow && arrow.pickup == AbstractArrow.Pickup.ALLOWED) { arrow.setNoPhysics(true); } return true;
    }
    public static boolean pickup(AbstractArrow arrow, Player player) {
        if (!(player instanceof ServerPlayer serverPlayer) || !serverPlayer.server.isSameThread()) { return true; }
        var service = InstanceService.find(serverPlayer.server);
        try {
            if (service == null) { return !InstanceServiceDimension.isDungeon(arrow.level().dimension()); }
            if (service.itemReturns() != null && service.itemReturns().origin(arrow.getUUID()) != null) { service.itemReturns().suppressDuplicate(arrow); return false; }
            if (!service.projectiles().scoped(arrow)) { return true; }
            if (!service.itemReturnsAvailable() || !service.projectiles().canPickUp(arrow, serverPlayer)) { return false; }
            if (arrow.pickup == AbstractArrow.Pickup.CREATIVE_ONLY) { return true; }
            if (!ProjectileItems.readyForPickup(arrow, serverPlayer)) { return false; }
            service.projectiles().capture(arrow, serverPlayer.getUUID()); return false;
        }
        catch (java.io.IOException error) { if (WARNED.add(arrow)) { Saodg.LOGGER.warn("SAODG projectile escrow pending: {}", arrow.getUUID(), error); } return false; }
        catch (RuntimeException error) { if (WARNED.add(arrow)) { Saodg.LOGGER.warn("SAODG projectile pickup pending: {}", arrow.getUUID(), error); } return false; }
    }
    private ProjectileHooks() {}
}
