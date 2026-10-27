package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.integration.sao.SaoAreaHooks;
import cn.saodg.application.SkillAreaPolicy;
import net.minecraft.nbt.CompoundTag;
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
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.BlueRoseArts", remap = false)
public abstract class SaoBlueRoseMixin {
    @Redirect(method = "release", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/BlueRoseArts;store(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$store(CompoundTag data, Vec3 point, ServerPlayer source) { SaoAreaHooks.storeBlueRose(source, data, point); }
    @Inject(method = "center", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$center(ServerPlayer source, int slot, CallbackInfoReturnable<Vec3> callback) { SaoAreaHooks.centerBlueRose(source, slot, callback.getReturnValue()); }
    @Inject(method = "around", at = @At("HEAD"), remap = false, require = 0)
    private static void saodg$range(ServerPlayer source, Vec3 center, double radius, CallbackInfoReturnable<java.util.List<LivingEntity>> callback) { SkillAreaPolicy.query(source, center, radius); }
    @Inject(method = "ultTarget", at = @At("HEAD"), remap = false, require = 0)
    private static void saodg$holdingTarget(ServerPlayer source, CompoundTag data, CallbackInfoReturnable<LivingEntity> callback) { SaoAreaHooks.ultimateTarget(source); }
    private static String saodg$field(String key) {
        return switch (key) { case "roseVineUntil" -> "rose_vine"; case "roseDomainUntil" -> "rose_domain"; case "roseUltUntil" -> "rose_ult"; default -> null; };
    }
    @Inject(method = "release", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$release(ServerPlayer player, int style, int slot, CallbackInfo callback) { if (!SaoSkillHooks.active(player, "combat")) { callback.cancel(); } }
    @Inject(method = {"addStack", "freeze", "lock", "onHit", "frost"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfo callback) { if (!SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Inject(method = "roseUltBurst", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$ult(ServerPlayer source, CompoundTag data, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "rose_ult")) { callback.cancel(); } }
    @Inject(method = "lambda$findTarget$1", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$selected(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Inject(method = "lambda$around$0", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$areaTarget(ServerPlayer source, Vec3 center, double radius, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Inject(method = "frozen", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$frozen(LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaoSkillHooks.boundEffect(target, "rose_freeze")) { callback.setReturnValue(false); } }
    @Inject(method = "stacks", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$stacks(LivingEntity target, CallbackInfoReturnable<Integer> callback) { if (callback.getReturnValueI() > 0 && !SaoSkillHooks.boundEffect(target, "rose_frost")) { callback.setReturnValue(0); } }
    @Redirect(method = "addStack", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128451_(Ljava/lang/String;)I", remap = false), remap = false, require = 0)
    private static int saodg$previousStacks(CompoundTag data, String key, ServerPlayer source, LivingEntity target) { return key.equals("RoseFrost") && !SaoSkillHooks.boundEffect(target, "rose_frost") ? 0 : data.getInt(key); }
    @Redirect(method = {"addStack", "freeze"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$effectOrigin(CompoundTag data, String key, long until, ServerPlayer source, LivingEntity target) {
        String family = key.equals("RoseFrostUntil") ? "rose_frost" : key.equals("BlueRoseFrozenUntil") ? "rose_freeze" : null;
        if (family == null || data == target.getPersistentData() && SaoSkillHooks.bindEffect(source, target, family)) { data.putLong(key, until); }
    }
    @Redirect(method = {"release", "tick"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getPersistentData()Lnet/minecraft/nbt/CompoundTag;", remap = false), remap = false, require = 0)
    private static CompoundTag saodg$recipient(LivingEntity target, ServerPlayer source) { return SaoSkillHooks.targetTag(source, target); }
    @Redirect(method = {"release", "tick"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$write(CompoundTag data, String key, long until, ServerPlayer source) {
        String field = saodg$field(key);
        if (field != null && until > 0) {
            if (!SaoSkillHooks.cast(source)) { return; }
            SaoSkillHooks.started(source, field); SaoAreaHooks.startedBlueRose(source, field);
        }
        String target = key.equals("RoseRootUntil") ? "rose_root" : key.equals("BlueRoseFrozenUntil") ? "rose_freeze" : null;
        if (target == null || SaoSkillHooks.bindTargetTag(source, data, target)) { data.putLong(key, until); }
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128454_(Ljava/lang/String;)J", remap = false), remap = false, require = 0)
    private static long saodg$fieldTime(CompoundTag data, String key, ServerPlayer source) {
        String field = saodg$field(key); return field != null && !SaoSkillHooks.active(source, field) ? Long.MIN_VALUE : data.getLong(key);
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128471_(Ljava/lang/String;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$ultActive(CompoundTag data, String key, ServerPlayer source) { return (!key.equals("roseUltActive") || SaoSkillHooks.active(source, "rose_ult")) && data.getBoolean(key); }
    @Redirect(method = "frost", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$damage(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "addStack", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$selfEffect(ServerPlayer target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = {"freeze", "tick"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20334_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$motion(LivingEntity target, double x, double y, double z, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, new Vec3(x, y, z))) { target.setDeltaMovement(x, y, z); } }
}
