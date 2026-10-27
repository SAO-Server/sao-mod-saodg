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

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.BreathMoves", remap = false)
public abstract class SaoBreathMovesMixin {
    @Inject(method = "start", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$start(ServerPlayer player, int kind, int slot, boolean charged, CallbackInfo callback) { if (!SaoSkillHooks.cast(player)) { callback.cancel(); } }
    @Inject(method = "start", at = @At("TAIL"), remap = false, require = 0)
    private static void saodg$started(ServerPlayer player, int kind, int slot, boolean charged, CallbackInfo callback) { SaoSkillHooks.started(player, "breath"); }
    @Inject(method = {"thunder", "water"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$origin(ServerPlayer player, int kind, int slot, int age, boolean charged, CallbackInfo callback) { if (!SaoSkillHooks.active(player, "breath")) { callback.cancel(); } }
    @Inject(method = {"lambda$area$0", "lambda$pull$1"}, at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Redirect(method = {"dash"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$dash(ServerPlayer target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = {"lift", "hover", "slam"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20334_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$motion(ServerPlayer target, double x, double y, double z, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, new Vec3(x, y, z))) { target.setDeltaMovement(x, y, z); } }
    @Redirect(method = "pull", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$pull(LivingEntity target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "area", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "area", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "area", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20334_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$areaMotion(LivingEntity target, double x, double y, double z, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, new Vec3(x, y, z))) { target.setDeltaMovement(x, y, z); } }
}
