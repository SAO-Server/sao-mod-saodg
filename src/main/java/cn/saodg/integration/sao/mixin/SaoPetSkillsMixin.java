package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Exact r234 invocation names. This class is disabled by the plugin for any other binary. */
@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.PetSkills", remap = false)
public abstract class SaoPetSkillsMixin {
    @Inject(method = "tryCast", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$cast(@Coerce Object pet, LivingEntity target, CompoundTag state, CallbackInfo callback) {
        if (!(pet instanceof Entity source) || !SaodgApi.canCast(source) || target != null && !SaodgApi.canHarm(source, target)) { callback.cancel(); }
    }
    @Inject(method = "execute", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$execute(@Coerce Object pet, LivingEntity target, int skill, CallbackInfo callback) {
        if (!(pet instanceof Entity source) || !SaodgApi.canCast(source) || target != null && !SaodgApi.canHarm(source, target)) { callback.cancel(); }
    }
    @Inject(method = "lambda$execute$0", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$area(@Coerce Object pet, Vec3 center, double radius, LivingEntity candidate, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ() && (!(pet instanceof Entity source) || !SaodgApi.canHarm(source, candidate))) { callback.setReturnValue(false); }
    }
    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, @Coerce Object pet, LivingEntity focus, int skill) {
        return pet instanceof Entity source && SaodgApi.canHarm(source, target) && target.hurt(damage, amount);
    }
    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, @Coerce Object pet, LivingEntity focus, int skill) {
        return pet instanceof Entity source && SaodgApi.canHarm(source, target) && target.addEffect(effect);
    }
    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_147240_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$knockback(LivingEntity target, double strength, double x, double z, @Coerce Object pet, LivingEntity focus, int skill) {
        if (pet instanceof Entity source && SaodgApi.canHarm(source, target)) { target.knockback(strength, x, z); }
    }
    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$velocity(LivingEntity target, Vec3 velocity, @Coerce Object pet, LivingEntity focus, int skill) {
        if (pet instanceof Entity source && SaodgApi.canHarm(source, target)) { target.setDeltaMovement(velocity); }
    }
    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20254_(I)V", remap = false), remap = false, require = 0)
    private static void saodg$fire(LivingEntity target, int seconds, @Coerce Object pet, LivingEntity focus, int skill) {
        if (pet instanceof Entity source && SaodgApi.canHarm(source, target)) { target.setSecondsOnFire(seconds); }
    }
}
