package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczHooks;
import cn.saodg.application.ProjectileEffectScope;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.util.block.ProjectileExplosion", remap = false)
public abstract class TaczExplosionMixin {
    @Shadow(remap = false) @Final private Entity exploder;
    @Shadow(remap = false) @Final private double x;
    @Shadow(remap = false) @Final private double y;
    @Shadow(remap = false) @Final private double z;
    @Inject(method = "m_46061_", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$origin(CallbackInfo callback) { if (!TaczHooks.explosionStart(exploder, new Vec3(x, y, z))) { callback.cancel(); } }
    @Redirect(method = "m_46061_", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private boolean saodg$hurt(Entity target, DamageSource source, float damage) {
        if (!TaczHooks.explosion(exploder, target, new Vec3(x, y, z))) { return false; }
        return exploder instanceof Projectile projectile ? ProjectileEffectScope.damage(projectile, target, new Vec3(x, y, z), source, damage) : target.hurt(source, damage);
    }
    @Redirect(method = "m_46061_", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private void saodg$motion(Entity target, Vec3 velocity) { if (TaczHooks.movement(exploder, target, new Vec3(x, y, z), velocity)) { target.setDeltaMovement(velocity); } }
    @Inject(method = "m_46061_", at = @At("RETURN"), remap = false, require = 0)
    private void saodg$finalize(CallbackInfo callback) {
        if (!TaczHooks.scoped(exploder)) { return; }
        var explosion = (Explosion) (Object) this; explosion.getToBlow().clear();
        explosion.getHitPlayers().clear(); // Dungeon members never receive a client-side blast impulse.
    }
}
