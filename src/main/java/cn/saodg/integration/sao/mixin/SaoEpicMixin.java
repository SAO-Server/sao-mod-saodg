package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoAreaHooks;
import cn.saodg.integration.sao.SaoEpicHooks;
import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.EpicACGWeaponSkills", remap = false)
public abstract class SaoEpicMixin {
    private static final String SAODG$EPIC = "cn.blockforge.generated.mod1cab0b39.EpicACGWeaponSkills";
    @Inject(method = "cast", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$cast(ServerPlayer source, CallbackInfo callback) { if (!SaoSkillHooks.cast(source)) { callback.cancel(); } }
    @Inject(method = "select", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$select(ServerPlayer source, CallbackInfo callback) { if (AssetGuard.frozen(source)) { callback.cancel(); } }
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$assetPause(ServerPlayer source, CallbackInfo callback) { if (AssetGuard.frozen(source)) { callback.cancel(); } }
    @Inject(method = "consumeEnergy", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$beforePayment(ServerPlayer source, int amount, CallbackInfoReturnable<Boolean> callback) { if (!SaoSkillHooks.cast(source) || !SaoSkillHooks.queueCapacity(source.server)) { callback.setReturnValue(false); } }
    @Inject(method = "consumeEnergy", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$paid(ServerPlayer source, int amount, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaoEpicHooks.accepted(source)) { callback.setReturnValue(false); } }
    @Redirect(method = {"tick", "castSingleSword", "castDualBlade", "castRapier", "castBow", "castScythe"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128405_(Ljava/lang/String;I)V", remap = false), remap = false, require = 0)
    private static void saodg$state(CompoundTag data, String key, int value, ServerPlayer source) {
        if (!key.equals("acgSkillActive") && !key.equals("acgSkillAge") || SaoEpicHooks.allowed(source)) { data.putInt(key, value); }
    }
    @Redirect(method = {"castSingleSword", "castDualBlade", "castRapier", "castBow", "castScythe"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128379_(Ljava/lang/String;Z)V", remap = false), remap = false, require = 0)
    private static void saodg$invincibilityState(CompoundTag data, String key, boolean value, ServerPlayer source) { if (!key.equals("acgSkillInvincible") || SaoEpicHooks.allowed(source)) { data.putBoolean(key, value); } }
    @Inject(method = "finish", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$finish(ServerPlayer source, String name, CallbackInfo callback) { if (!SaoEpicHooks.finish(source)) { callback.cancel(); } }
    @Inject(method = "finish", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$completed(ServerPlayer source, String name, CallbackInfo callback) { SaoEpicHooks.completed(source); }
    @Inject(method = "reset", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$reset(Player player, CallbackInfo callback) { SaoEpicHooks.reset(player); }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/EpicACGWeaponSkills;areaStrike(Lnet/minecraft/server/level/ServerPlayer;DFILnet/minecraft/world/effect/MobEffect;I)V", remap = false), remap = false, require = 0)
    private static void saodg$area(ServerPlayer source, double radius, float scale, int knockback, MobEffect effect, int duration) {
        SaoEpicHooks.area(source, () -> SaoAreaHooks.invokeNative(SAODG$EPIC, "areaStrike", new Class<?>[] {ServerPlayer.class, double.class, float.class, int.class, MobEffect.class, int.class}, source, radius, scale, knockback, effect, duration));
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/EpicACGWeaponSkills;fireSpecialArrow(Lnet/minecraft/server/level/ServerPlayer;Z)V", remap = false), remap = false, require = 0)
    private static void saodg$arrow(ServerPlayer source, boolean charged) { SaoEpicHooks.arrow(source, charged); }
    @Inject(method = {"areaStrike", "dashForward", "fireSpecialArrow"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$ongoing(ServerPlayer source, CallbackInfo callback) { if (!SaoEpicHooks.allowed(source)) { callback.cancel(); } }
    @Inject(method = "deal", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, float amount, CallbackInfo callback) { if (!SaoEpicHooks.allowed(source) || !SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Inject(method = "lambda$areaStrike$0", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$query(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && (!SaoEpicHooks.allowed(source) || !SaodgApi.canHarm(source, target))) { callback.setReturnValue(false); } }
    @Redirect(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128471_(Ljava/lang/String;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$invincible(CompoundTag data, String key, LivingHurtEvent event) { return (!key.equals("acgSkillInvincible") || event.getEntity() instanceof ServerPlayer source && SaoEpicHooks.allowed(source)) && data.getBoolean(key); }
    @Redirect(method = "areaStrike", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoEpicHooks.allowed(source) && SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "areaStrike", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/ElementalArts;mark(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/LivingEntity;I)V", remap = false), remap = false, require = 0)
    private static void saodg$mark(ServerPlayer source, LivingEntity target, int strength) { if (SaoEpicHooks.allowed(source) && SaodgApi.canHarm(source, target)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.ElementalArts", "mark", new Class<?>[] {ServerPlayer.class, LivingEntity.class, int.class}, source, target, strength); } }
    @Redirect(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$shield(ServerPlayer target, MobEffectInstance effect, LivingHurtEvent event) { return SaoSkillHooks.effect(target, target, effect) && target.addEffect(effect); }
    @Redirect(method = "deal", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaoEpicHooks.allowed(source) && SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "dashForward", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_6021_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$teleport(ServerPlayer source, double x, double y, double z) { SaoEpicHooks.teleport(source, x, y, z); }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$motion(ServerPlayer target, Vec3 velocity, ServerPlayer source) { if (SaoEpicHooks.allowed(source) && SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "fireSpecialArrow", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;m_7967_(Lnet/minecraft/world/entity/Entity;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$join(ServerLevel world, Entity arrow, ServerPlayer source) { return SaoEpicHooks.allowed(source) && world.addFreshEntity(arrow); }
    @Redirect(method = {"tick", "fireSpecialArrow"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;m_8767_(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I", remap = false), remap = false, require = 0)
    private static int saodg$particles(ServerLevel world, ParticleOptions particle, double x, double y, double z, int count, double dx, double dy, double dz, double speed, ServerPlayer source) { return SaoEpicHooks.allowed(source) ? world.sendParticles(particle, x, y, z, count, dx, dy, dz, speed) : 0; }
    @Redirect(method = "fireSpecialArrow", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;m_5594_(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V", remap = false), remap = false, require = 0)
    private static void saodg$sound(ServerLevel world, Player excluded, BlockPos position, SoundEvent sound, SoundSource category, float volume, float pitch, ServerPlayer source) { if (SaoEpicHooks.allowed(source)) { world.playSound(excluded, position, sound, category, volume, pitch); } }
    @Redirect(method = {"tick", "castSingleSword", "castDualBlade", "castRapier", "castBow", "castScythe", "finish"}, at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/SaoNetwork;blade(Lnet/minecraft/server/level/ServerPlayer;Lcn/blockforge/generated/mod1cab0b39/SaoNetwork$BladeFx;)V", remap = false), remap = false, require = 0)
    private static void saodg$fx(ServerPlayer source, @Coerce Object packet) { if (SaoEpicHooks.allowed(source)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.SaoNetwork", "blade", new Class<?>[] {ServerPlayer.class, packet.getClass()}, source, packet); } }
}
