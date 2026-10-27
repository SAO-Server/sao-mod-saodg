package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczHooks;
import cn.saodg.integration.tacz.TaczOrigins;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

@Pseudo
@Mixin(targets = "com.tacz.guns.item.ModernKineticGunScriptAPI", remap = false)
public abstract class TaczScriptMixin {
    @Shadow(remap = false) private LivingEntity shooter;
    @Shadow(remap = false) private ItemStack itemStack;
    @Inject(method = "shootOnce", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$shoot(boolean consume, CallbackInfo callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack) || !TaczHooks.mayShoot(shooter, itemStack)) { callback.cancel(); } }
    @ModifyArg(method = "shootOnce", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/util/CycleTaskHelper;addCycleTask(Ljava/util/function/BooleanSupplier;JI)V", remap = false), index = 0, remap = false, require = 0)
    private BooleanSupplier saodg$burst(BooleanSupplier nativeAction) { return TaczHooks.burst(this, nativeAction, shooter, itemStack); }
    @ModifyArg(method = "safeAsyncTask", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/util/CycleTaskHelper;addCycleTask(Ljava/util/function/BooleanSupplier;JJI)V", remap = false), index = 0, remap = false, require = 0)
    private BooleanSupplier saodg$task(BooleanSupplier nativeAction) { return TaczOrigins.task(this, nativeAction, shooter, itemStack, false); }
    @Inject(method = {"getNbt", "getEntityUtil"}, at = @At("RETURN"), remap = false, require = 0)
    private void saodg$accessor(CallbackInfoReturnable<Object> callback) { TaczOrigins.bindAccessor(this, callback.getReturnValue(), shooter, itemStack); }
    @Inject(method = "reduceAmmoOnce", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$debit(CallbackInfoReturnable<Boolean> callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.setReturnValue(false); } }
    @Inject(method = {"consumeAmmoFromPlayer", "putAmmoInMagazine", "removeAmmoFromMagazine"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$ammo(int amount, CallbackInfoReturnable<Integer> callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.setReturnValue(0); } }
    @Inject(method = {"setAmmoInBarrel", "setOverheatLocked"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$barrel(boolean present, CallbackInfo callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.cancel(); } }
    @Inject(method = "setHeatAmount", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$heat(float amount, CallbackInfo callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.cancel(); } }
    @Inject(method = {"adjustShootInterval", "adjustReloadTime", "adjustBoltTime"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$timing(long time, CallbackInfo callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.cancel(); } }
    @Inject(method = "cacheScriptData", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$cache(CallbackInfo callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.cancel(); } }
    @Inject(method = "modifyProperty", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$property(@Coerce Object key, Class<?> type, Object fallback, CallbackInfoReturnable<Object> callback) { if (!TaczOrigins.mutableApi(this, shooter, itemStack)) { callback.setReturnValue(fallback); } }
}
