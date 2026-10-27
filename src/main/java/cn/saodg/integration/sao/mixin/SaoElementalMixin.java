package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoAreaHooks;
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
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.ElementalArts", remap = false)
public abstract class SaoElementalMixin {
    private static final String SAODG$ELEMENTAL = "cn.blockforge.generated.mod1cab0b39.ElementalArts";
    private static String saodg$family(String key) {
        return switch (key) { case "SaoBladeLock" -> "blade_lock"; case "ElementalSlowUntil" -> "elemental_slow"; case "BloodBrandUntil" -> "blood_brand"; case "FallenRoseMarkUntil" -> "fallen_rose"; default -> null; };
    }
    @Inject(method = "start", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$start(ServerPlayer source, int style, int slot, boolean eternal, CallbackInfo callback) { if (!SaoSkillHooks.cast(source)) { callback.cancel(); } }
    @Redirect(method = "start", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128379_(Ljava/lang/String;Z)V", remap = false), remap = false, require = 0)
    private static void saodg$started(CompoundTag data, String key, boolean value, ServerPlayer source) {
        if (key.equals("elementalActive") && value) { if (!SaoSkillHooks.cast(source)) { return; } SaoSkillHooks.started(source, "elemental"); }
        data.putBoolean(key, value);
    }
    @Inject(method = {"scytheSlash", "scytheHook", "scytheBrand", "scytheChain", "scytheSlam", "sweepTick", "scytheField", "field", "capture"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$ongoing(ServerPlayer source, CompoundTag data, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "elemental")) { callback.cancel(); } }
    @Inject(method = "hit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$hitOrigin(ServerPlayer source, int style, int slot, CallbackInfo callback) { if (!SaoSkillHooks.active(source, "elemental")) { callback.cancel(); } }
    @Inject(method = "scytheDamage", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$damageTarget(ServerPlayer source, LivingEntity target, float amount, CallbackInfoReturnable<Boolean> callback) { if (!SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Inject(method = "mark", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$markTarget(ServerPlayer source, LivingEntity target, int strength, CallbackInfo callback) { if (!SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Inject(method = {"damage", "scytheHit"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$normal(LivingDamageEvent event, ServerPlayer source, CallbackInfo callback) { if (!SaodgApi.canHarm(source, event.getEntity())) { callback.cancel(); } }
    @Inject(method = {"lambda$field$11", "lambda$hit$8", "lambda$nearest$7", "lambda$scytheField$6", "lambda$sweepTick$5", "lambda$scytheSlam$4", "lambda$scytheBrand$3", "lambda$scytheHook$2", "lambda$scytheSlash$1", "lambda$tick$0"}, at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$query(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && (!SaoSkillHooks.active(source, "elemental") || !SaodgApi.canHarm(source, target))) { callback.setReturnValue(false); } }
    @Redirect(method = {"tick", "capture"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128347_(Ljava/lang/String;D)V", remap = false), remap = false, require = 0)
    private static void saodg$captured(CompoundTag data, String key, double value, ServerPlayer source) {
        data.putDouble(key, value);
        if (key.equals("elementalZ")) { SaoAreaHooks.captured(source, "elemental", new Vec3(data.getDouble("elementalX"), data.getDouble("elementalY"), value)); }
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/ElementalArts;field(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/nbt/CompoundTag;IZ)V", remap = false), remap = false, require = 0)
    private static void saodg$field(ServerPlayer source, CompoundTag data, int radius, boolean strong) {
        var point = new Vec3(data.getDouble("elementalX"), data.getDouble("elementalY"), data.getDouble("elementalZ"));
        SaoAreaHooks.atSaved(source, "elemental", point, () -> SaoAreaHooks.invokeNative(SAODG$ELEMENTAL, "field", new Class<?>[] {ServerPlayer.class, CompoundTag.class, int.class, boolean.class}, source, data, radius, strong));
    }
    @Redirect(method = {"tick", "scytheTick"}, at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/ElementalArts;hit(Lnet/minecraft/server/level/ServerPlayer;II)V", remap = false), remap = false, require = 0)
    private static void saodg$fixedHit(ServerPlayer source, int style, int slot) {
        var data = (CompoundTag) SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.PlayerData", "get", new Class<?>[] {net.minecraft.world.entity.player.Player.class}, source);
        var point = new Vec3(data.getDouble("elementalX"), data.getDouble("elementalY"), data.getDouble("elementalZ"));
        SaoAreaHooks.atSaved(source, "elemental", point, () -> SaoAreaHooks.invokeNative(SAODG$ELEMENTAL, "hit", new Class<?>[] {ServerPlayer.class, int.class, int.class}, source, style, slot));
    }
    @Redirect(method = {"scytheHook", "scytheChain"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_6021_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$teleport(ServerPlayer source, double x, double y, double z) { SaoSkillHooks.teleport(source, x, y, z); }
    @Redirect(method = "scytheHook", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20334_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$motion(LivingEntity target, double x, double y, double z, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, new Vec3(x, y, z))) { target.setDeltaMovement(x, y, z); } }
    @Redirect(method = {"tick", "scytheSlash", "scytheHook", "scytheSlam", "scytheField", "hit", "field"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.active(source, "elemental") && SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "scytheHit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$normalEffect(LivingEntity target, MobEffectInstance effect, LivingDamageEvent event, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = {"scytheDamage", "hit", "mark"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "scytheHit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$normalHurt(LivingEntity target, DamageSource damage, float amount, LivingDamageEvent event, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = {"scytheDamage", "hit", "mark"}, at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/Balance;pierce(Lnet/minecraft/world/entity/LivingEntity;)V", remap = false), remap = false, require = 0)
    private static void saodg$pierce(LivingEntity target, ServerPlayer source) { if (SaodgApi.canHarm(source, target)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.Balance", "pierce", new Class<?>[] {LivingEntity.class}, target); } }
    @Redirect(method = "scytheHit", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/Balance;pierce(Lnet/minecraft/world/entity/LivingEntity;)V", remap = false), remap = false, require = 0)
    private static void saodg$normalPierce(LivingEntity target, LivingDamageEvent event, ServerPlayer source) { if (SaodgApi.canHarm(source, target)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.Balance", "pierce", new Class<?>[] {LivingEntity.class}, target); } }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20254_(I)V", remap = false), remap = false, require = 0)
    private static void saodg$fire(LivingEntity target, int seconds, ServerPlayer source) { if (SaodgApi.canHarm(source, target)) { target.setSecondsOnFire(seconds); } }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_5634_(F)V", remap = false), remap = false, require = 0)
    private static void saodg$heal(ServerPlayer target, float amount, ServerPlayer source) { if (SaoSkillHooks.support(source, target)) { target.heal(amount); } }
    @Redirect(method = {"tick", "scytheSlash", "scytheHook", "scytheBrand", "scytheSlam", "scytheField", "mark", "field"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getPersistentData()Lnet/minecraft/nbt/CompoundTag;", remap = false), remap = false, require = 0)
    private static CompoundTag saodg$targetData(LivingEntity target, ServerPlayer source) { return SaoSkillHooks.targetTag(source, target); }
    @Redirect(method = "scytheHit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getPersistentData()Lnet/minecraft/nbt/CompoundTag;", remap = false), remap = false, require = 0)
    private static CompoundTag saodg$normalData(LivingEntity target, LivingDamageEvent event, ServerPlayer source) { return SaoSkillHooks.targetTag(source, target); }
    @Redirect(method = {"tick", "scytheSlash", "scytheHook", "scytheBrand", "scytheSlam", "scytheField", "mark", "field"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$targetWrite(CompoundTag data, String key, long until, ServerPlayer source) { String family = saodg$family(key); if (family == null || SaoSkillHooks.bindTargetTag(source, data, family)) { data.putLong(key, until); } }
    @Redirect(method = "scytheHit", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$normalWrite(CompoundTag data, String key, long until, LivingDamageEvent event, ServerPlayer source) { String family = saodg$family(key); if (family == null || until == 0 || SaoSkillHooks.bindTargetTag(source, data, family)) { data.putLong(key, until); } }
    @Redirect(method = {"mark", "field"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128451_(Ljava/lang/String;)I", remap = false), remap = false, require = 0)
    private static int saodg$stacks(CompoundTag data, String key, ServerPlayer source) { return key.equals("FallenRoseMark") && !SaoSkillHooks.boundTargetTag(source, data, "fallen_rose") ? 0 : data.getInt(key); }
    @Redirect(method = "scytheHit", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128454_(Ljava/lang/String;)J", remap = false), remap = false, require = 0)
    private static long saodg$brand(CompoundTag data, String key, LivingDamageEvent event, ServerPlayer source) { return key.equals("BloodBrandUntil") && !SaoSkillHooks.boundTargetTag(source, data, "blood_brand") ? Long.MIN_VALUE : data.getLong(key); }
}
