package cn.saodg.integration.tacz.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.tacz.TaczHooks;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = {"com.tacz.guns.entity.shooter.LivingEntityFireSelect", "com.tacz.guns.entity.shooter.LivingEntityShoot"}, remap = false)
public abstract class TaczOperatorMixin {
    @Shadow(remap = false) @Final private LivingEntity shooter;
    @Inject(method = "fireSelect", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$mode(CallbackInfo callback) { if (!TaczHooks.mutable(shooter) || !SaodgApi.canCast(shooter)) { callback.cancel(); } }
    @Inject(method = "consumeAmmoFromPlayer", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$consume(int amount, ItemStack weapon, boolean check, CallbackInfo callback) { if (!TaczHooks.mutable(shooter)) { callback.cancel(); } }
}
