package cn.saodg.integration.tacz.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.SkillMovementPolicy;
import cn.saodg.integration.tacz.TaczHooks;
import cn.saodg.integration.tacz.TaczOrigins;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Supplier;

@Pseudo
@Mixin(targets = "com.tacz.guns.item.ModernKineticGunItem", remap = false)
public abstract class TaczGunMixin {
    @Redirect(method = "startReload", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/item/ModernKineticGunScriptAPI;setDataHolder(Lcom/tacz/guns/entity/shooter/ShooterDataHolder;)V", remap = false), remap = false, require = 0)
    private void saodg$reloadStart(@Coerce Object api, @Coerce Object holder) { TaczOrigins.attach(api, holder, "reload", true); }
    @Redirect(method = {"tickReload", "interruptReload"}, at = @At(value = "INVOKE", target = "Lcom/tacz/guns/item/ModernKineticGunScriptAPI;setDataHolder(Lcom/tacz/guns/entity/shooter/ShooterDataHolder;)V", remap = false), remap = false, require = 0)
    private void saodg$reloadOrigin(@Coerce Object api, @Coerce Object holder) { TaczOrigins.attach(api, holder, "reload", false); }
    @Redirect(method = "startBolt", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/item/ModernKineticGunScriptAPI;setDataHolder(Lcom/tacz/guns/entity/shooter/ShooterDataHolder;)V", remap = false), remap = false, require = 0)
    private void saodg$boltStart(@Coerce Object api, @Coerce Object holder) { TaczOrigins.attach(api, holder, "bolt", true); }
    @Redirect(method = "tickBolt", at = @At(value = "INVOKE", target = "Lcom/tacz/guns/item/ModernKineticGunScriptAPI;setDataHolder(Lcom/tacz/guns/entity/shooter/ShooterDataHolder;)V", remap = false), remap = false, require = 0)
    private void saodg$boltOrigin(@Coerce Object api, @Coerce Object holder) { TaczOrigins.attach(api, holder, "bolt", false); }
    @Redirect(method = {"shoot", "melee", "tickHeat", "modifyProperty", "doBulletSpread"}, at = @At(value = "INVOKE", target = "Lcom/tacz/guns/item/ModernKineticGunScriptAPI;setDataHolder(Lcom/tacz/guns/entity/shooter/ShooterDataHolder;)V", remap = false), remap = false, require = 0)
    private void saodg$immediate(@Coerce Object api, @Coerce Object holder) { TaczOrigins.attach(api, holder, "immediate", true); }
    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$shoot(@Coerce Object data, ItemStack weapon, Supplier<Float> pitch, Supplier<Float> yaw, LivingEntity source, CallbackInfo callback) { if (!TaczHooks.mayShoot(source, weapon)) { callback.cancel(); } }
    @Inject(method = {"startBolt", "startReload"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$reload(@Coerce Object data, ItemStack weapon, LivingEntity source, CallbackInfoReturnable<Boolean> callback) { if (!TaczHooks.mutable(source) || !SaodgApi.canCast(source)) { callback.setReturnValue(false); } }
    @Inject(method = "tickHeat", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$heat(@Coerce Object data, ItemStack weapon, LivingEntity source, CallbackInfo callback) { if (!TaczHooks.mutable(source)) { callback.cancel(); } }
    @Inject(method = "doPerLivingHurt", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$melee(LivingEntity source, LivingEntity target, float knockback, float damage, List<?> effects, CallbackInfo callback) { if (!SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Redirect(method = "doPerLivingHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_147240_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$knockback(LivingEntity target, double strength, double x, double z, LivingEntity source) {
        var motion = target.getDeltaMovement().add(new Vec3(-x, 0, -z).normalize().scale(strength)).add(0, .4, 0);
        if (SaodgApi.canHarm(source, target) && SkillMovementPolicy.allows(target, target.position().add(motion), false)) { target.knockback(strength, x, z); }
    }
}
