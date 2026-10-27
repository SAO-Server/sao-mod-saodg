package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.WeaponPresentation", remap = false)
public abstract class SaoWeaponPresentationMixin {
    @Inject(method = "release", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$release(ServerPlayer source, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "combat")) { callback.cancel(); } }
    @Inject(method = "execute", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$execute(LivingDamageEvent event, ServerPlayer source, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "combat") || !SaodgApi.canHarm(source, event.getEntity())) { callback.cancel(); } }
    @Inject(method = "lambda$release$0", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Redirect(method = "release", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getPersistentData()Lnet/minecraft/nbt/CompoundTag;", remap = false), remap = false, require = 0)
    private static CompoundTag saodg$targetData(LivingEntity target, ServerPlayer source) { return SaoSkillHooks.targetTag(source, target); }
    @Redirect(method = "release", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$write(CompoundTag data, String key, long until, ServerPlayer source) { if (!key.equals("ElementalSlowUntil") || SaoSkillHooks.bindTargetTag(source, data, "elemental_slow")) { data.putLong(key, until); } }
}
