package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.ProjectileHooks;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrowableProjectile.class)
public abstract class ThrowableLifecycleMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void saodg$holdTick(CallbackInfo callback) { if (ProjectileHooks.hold((ThrowableProjectile) (Object) this)) { callback.cancel(); } }
}
