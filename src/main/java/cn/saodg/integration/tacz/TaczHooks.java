package cn.saodg.integration.tacz;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.application.SkillMovementPolicy;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;

/** The native gun owns ammunition, spread and damage. This adapter grants instance effect permission only. */
public final class TaczHooks {
    public static final String BULLET = "com.tacz.guns.entity.EntityKineticBullet";
    public static final String SCRIPT = "com.tacz.guns.item.ModernKineticGunScriptAPI";
    public static final String GUN = "com.tacz.guns.item.ModernKineticGunItem";
    private static final String[] REQUIRED = {BULLET, SCRIPT, GUN, "com.tacz.guns.util.ExplodeUtil", "com.tacz.guns.util.block.ProjectileExplosion",
            "com.tacz.guns.api.util.LuaNbtAccessor", "com.tacz.guns.api.util.LuaEntityAccessor", "com.tacz.guns.entity.shooter.LivingEntityFireSelect", "com.tacz.guns.entity.shooter.LivingEntityShoot"};
    private static boolean ready() {
        try {
            for (String name : REQUIRED) { Class.forName(name, false, TaczHooks.class.getClassLoader()); }
            for (String name : REQUIRED) { if (!TaczMixinPlugin.applied(name)) { return false; } }
            return TaczMixinPlugin.matches(BULLET + "$MaybeMultipartEntity");
        } catch (ClassNotFoundException | LinkageError error) { return false; }
    }
    public static boolean known(Entity entity) { return entity.getClass().getName().equals(BULLET) && TaczMixinPlugin.applied(BULLET); }
    public static boolean gun(ItemStack stack) { return stack.getItem().getClass().getName().equals(GUN) && ready(); }
    public static boolean scoped(Entity entity) { return entity != null && (InstanceServiceDimension.isDungeon(entity.level().dimension()) || SaodgApi.isManaged(entity)
            || entity.getPersistentData().getCompound("saodg").contains("run_id")); }
    public static boolean mutable(LivingEntity source) {
        return source != null && TaczOrigins.taskOwns(source) && (!(source.level() instanceof ServerLevel level) || TaczOrigins.sessionOpen(level.getServer()))
                && (!(source instanceof ServerPlayer player) || player.server.isSameThread() && player.server.getPlayerList().getPlayer(player.getUUID()) == player)
                && (!(source instanceof net.minecraft.world.entity.player.Player player) || !AssetGuard.frozen(player));
    }
    public static boolean mayShoot(LivingEntity source, ItemStack weapon) {
        if (!mutable(source)) { return false; }
        if (source instanceof ServerPlayer player && (!player.server.isSameThread() || player.server.getPlayerList().getPlayer(player.getUUID()) != player)) { return false; }
        if (!scoped(source)) { return true; }
        if (!(source instanceof ServerPlayer player) || player.server.getPlayerList().getPlayer(player.getUUID()) != player || !gun(weapon) || !SaodgApi.canCast(player)) { return false; }
        var service = InstanceService.find(player.server); return service != null && service.projectiles().mayFire(player, 1);
    }
    /** Each native cycle closes over its original body/run/dimension, including a burst's later rounds. */
    public static BooleanSupplier burst(Object api, BooleanSupplier nativeAction, LivingEntity source, ItemStack weapon) {
        return TaczOrigins.task(api, nativeAction, source, weapon, true);
    }
    public static boolean impact(Projectile bullet, HitResult hit) {
        if (!scoped(bullet)) { return true; }
        if (!(bullet.level() instanceof ServerLevel world)) { return false; }
        var service = InstanceService.find(world.getServer());
        return service != null && known(bullet) && service.projectiles().canImpact(bullet, hit);
    }
    public static boolean hit(Projectile bullet, Entity target) { return !scoped(bullet) && !scoped(target) || known(bullet) && SaodgApi.canHarm(bullet, target); }
    public static boolean multipart(Projectile bullet, Object record) {
        if (!scoped(bullet)) { return true; }
        try {
            var type = record.getClass();
            if (!type.getName().equals(BULLET + "$MaybeMultipartEntity")) { return false; }
            return hit(bullet, (Entity) type.getMethod("core").invoke(record)) && hit(bullet, (Entity) type.getMethod("hitPart").invoke(record));
        } catch (ReflectiveOperationException | ClassCastException error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG TACZ multipart hit inspection failed", error);
            return false;
        }
    }
    public static boolean targetAfterEvent(Projectile bullet, net.minecraftforge.eventbus.api.Event event) {
        if (!scoped(bullet) || !event.getClass().getName().equals("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre")) { return true; }
        try { return hit(bullet, (Entity) event.getClass().getMethod("getHurtEntity").invoke(event)); }
        catch (ReflectiveOperationException | ClassCastException error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG TACZ pre-hurt entity inspection failed", error);
            return false;
        }
    }
    public static boolean explosion(Entity exploder, Entity target, Vec3 center) {
        if (!scoped(exploder) && !scoped(target)) { return true; }
        if (!(exploder instanceof Projectile bullet) || !known(bullet) || !(bullet.level() instanceof ServerLevel world)) { return false; }
        var service = InstanceService.find(world.getServer());
        return service != null && service.projectiles().canAffectAt(bullet, target, center);
    }
    public static boolean explosionStart(Entity exploder, Vec3 center) {
        return !scoped(exploder) || exploder instanceof Projectile bullet && impact(bullet, BlockHitResult.miss(center, net.minecraft.core.Direction.UP, net.minecraft.core.BlockPos.containing(center)));
    }
    public static boolean movement(Entity exploder, Entity target, Vec3 center, Vec3 velocity) {
        return explosion(exploder, target, center) && SkillMovementPolicy.allows(target, target.position().add(velocity), false);
    }
    private TaczHooks() {}
}
