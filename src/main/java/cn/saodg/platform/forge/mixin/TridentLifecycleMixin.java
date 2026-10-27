package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.ProjectileHooks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrownTrident;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownTrident.class)
public abstract class TridentLifecycleMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void saodg$holdBeforeLoyalty(CallbackInfo callback) { if (ProjectileHooks.hold((ThrownTrident) (Object) this)) { callback.cancel(); } }
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void saodg$pickup(Player player, CallbackInfo callback) { if (!ProjectileHooks.pickup((ThrownTrident) (Object) this, player)) { callback.cancel(); } }
}
