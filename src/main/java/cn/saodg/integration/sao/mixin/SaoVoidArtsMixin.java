package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.VoidArts", remap = false)
public abstract class SaoVoidArtsMixin {
    @Inject(method = "cast", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$cast(ServerPlayer source, int slot, CallbackInfo callback) { if (!SaoSkillHooks.cast(source)) { callback.cancel(); } }
    @Redirect(method = "cast", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128379_(Ljava/lang/String;Z)V", remap = false), remap = false, require = 0)
    private static void saodg$started(CompoundTag data, String key, boolean value, ServerPlayer source) {
        if (key.equals("voidActive") && value) {
            if (!SaoSkillHooks.cast(source)) { return; }
            SaoSkillHooks.started(source, "void");
        }
        data.putBoolean(key, value);
    }
    @Inject(method = "strike", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$origin(ServerPlayer source, int slot, boolean empowered, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "void")) { callback.cancel(); } }
    @Inject(method = "blink", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$blinkOrigin(ServerPlayer source, Vec3 direction, double distance, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "void")) { callback.cancel(); } }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128405_(Ljava/lang/String;I)V", ordinal = 5, remap = false), remap = false, require = 0)
    private static void saodg$grant(CompoundTag data, String key, int value, ServerPlayer source) {
        // The pinned sixth putInt is the successful cast's 600-tick blessing, not its ordinary decrement/cleanup.
        if (!key.equals("voidBlessing") || SaoSkillHooks.active(source, "void")) { data.putInt(key, value); }
    }
    @Inject(method = "hit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$hit(ServerPlayer source, LivingEntity target, float amount, CallbackInfo callback) { if (!SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Inject(method = "normalHit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$normal(LivingDamageEvent event, ServerPlayer source, CallbackInfo callback) { if (!SaodgApi.canHarm(source, event.getEntity())) { callback.cancel(); } }
    @Inject(method = "lambda$strike$0", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Inject(method = "lambda$normalHit$2", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$normalTarget(LivingDamageEvent event, ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$movement(LivingEntity target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "blink", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_6021_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$teleport(ServerPlayer target, double x, double y, double z) { SaoSkillHooks.teleport(target, x, y, z); }
}
