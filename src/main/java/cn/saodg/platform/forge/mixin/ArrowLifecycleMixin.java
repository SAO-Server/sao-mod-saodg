package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.ProjectileHooks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
public abstract class ArrowLifecycleMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void saodg$holdTick(CallbackInfo callback) { if (ProjectileHooks.hold((AbstractArrow) (Object) this)) { callback.cancel(); } }
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void saodg$pickup(Player player, CallbackInfo callback) { if (!ProjectileHooks.pickup((AbstractArrow) (Object) this, player)) { callback.cancel(); } }
}
