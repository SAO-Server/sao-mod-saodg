package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczHooks;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

@Pseudo
@Mixin(targets = "com.tacz.guns.item.ModernKineticGunScriptAPI", remap = false)
public abstract class TaczScriptMixin {
    @Shadow(remap = false) private LivingEntity shooter;
    @Shadow(remap = false) private ItemStack itemStack;
    @Inject(method = "shootOnce", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$shoot(boolean consume, CallbackInfo callback) { if (!TaczHooks.mayShoot(shooter, itemStack)) { callback.cancel(); } }
    @ModifyArg(method = "shootOnce", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/util/CycleTaskHelper;addCycleTask(Ljava/util/function/BooleanSupplier;JI)V", remap = false), index = 0, remap = false, require = 0)
    private BooleanSupplier saodg$burst(BooleanSupplier nativeAction) { return TaczHooks.burst(nativeAction, shooter, itemStack); }
    @Inject(method = "reduceAmmoOnce", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$debit(CallbackInfoReturnable<Boolean> callback) { if (!TaczHooks.mutable(shooter)) { callback.setReturnValue(false); } }
    @Inject(method = {"consumeAmmoFromPlayer", "putAmmoInMagazine", "removeAmmoFromMagazine"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$ammo(int amount, CallbackInfoReturnable<Integer> callback) { if (!TaczHooks.mutable(shooter)) { callback.setReturnValue(0); } }
    @Inject(method = "setAmmoInBarrel", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$barrel(boolean present, CallbackInfo callback) { if (!TaczHooks.mutable(shooter)) { callback.cancel(); } }
}
