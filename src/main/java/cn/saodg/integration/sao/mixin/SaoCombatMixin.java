package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native combat retains its resource/cooldown loop; stale casts cannot release in a new instance. */
@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.Combat", remap = false)
public abstract class SaoCombatMixin {
    @Inject(method = "cast", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$cast(ServerPlayer player, int slot, CallbackInfo callback) { if (!SaoSkillHooks.cast(player)) { callback.cancel(); } }
    @Inject(method = "dodge", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$dodge(ServerPlayer player, CallbackInfo callback) { if (!SaoSkillHooks.cast(player)) { callback.cancel(); } }
    @Inject(method = "strike", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$release(ServerPlayer player, int style, int slot, CallbackInfo callback) { if (!SaoSkillHooks.active(player, "combat")) { callback.cancel(); } }
    @Inject(method = {"lambda$cast$0", "lambda$strike$1"}, at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Redirect(method = {"cast", "strike"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = {"cast", "strike"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$selfEffect(ServerPlayer target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "dodge", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$selfMovement(ServerPlayer target, Vec3 velocity, ServerPlayer source) {
        // Dodge is immediate and does not establish or renew an old sword cast's origin.
        if (SaoSkillHooks.movement(source, target, velocity) && SaoSkillHooks.cast(source)) { target.setDeltaMovement(velocity); }
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$castMovement(ServerPlayer target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.active(source, "combat") && SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$movement(LivingEntity target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_147240_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$knockback(LivingEntity target, double strength, double x, double z, ServerPlayer source) {
        var displacement = target.getDeltaMovement().add(new Vec3(-x, 0, -z).normalize().scale(strength)).add(0, .4, 0);
        if (SaoSkillHooks.movement(source, target, displacement)) { target.knockback(strength, x, z); }
    }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20254_(I)V", remap = false), remap = false, require = 0)
    private static void saodg$fire(LivingEntity target, int seconds, ServerPlayer source) { if (SaodgApi.canHarm(source, target)) { target.setSecondsOnFire(seconds); } }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_5634_(F)V", remap = false), remap = false, require = 0)
    private static void saodg$heal(ServerPlayer target, float amount, ServerPlayer source) { if (SaoSkillHooks.support(source, target)) { target.heal(amount); } }
}
