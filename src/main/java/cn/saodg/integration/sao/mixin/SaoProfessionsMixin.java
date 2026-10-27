package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.integration.sao.SaoProfessionAreaHooks;
import cn.saodg.integration.sao.SaoStatusHooks;
import net.minecraft.nbt.CompoundTag;
import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Iterator;
import java.util.List;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.Professions", remap = false)
public abstract class SaoProfessionsMixin {
    @Shadow(remap = false) @Final private static List<Object> SHOTS;
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/ProfessionExpansion;tick(Lnet/minecraft/server/level/ServerPlayer;I)V", remap = false), remap = false, require = 0)
    private static void saodg$passiveAreas(ServerPlayer source, int role) { SaoProfessionAreaHooks.tick(source, role); }
    @Inject(method = "cast", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$cast(ServerPlayer player, int slot, CallbackInfo callback) { if (!SaoSkillHooks.cast(player)) { callback.cancel(); } }
    @Inject(method = "select", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$select(ServerPlayer player, int role, CallbackInfo callback) { if (AssetGuard.frozen(player)) { callback.cancel(); } }
    @Inject(method = {"warrior", "mage"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$castOrigin(ServerPlayer player, int slot, int age, Vec3 target, CallbackInfo callback) { if (!SaoSkillHooks.active(player, "profession")) { callback.cancel(); } }
    @Inject(method = "isSkillTarget", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Inject(method = "hit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$hit(ServerPlayer source, LivingEntity target, float damage, int fire, int freeze, CallbackInfo callback) { if (!SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$freezeOrigin(CompoundTag data, String key, long until, ServerPlayer source, LivingEntity target) {
        if (!key.equals("SaoFrozenUntil") || data == target.getPersistentData() && SaoSkillHooks.bindEffect(source, target, "profession_freeze")) { data.putLong(key, until); }
    }
    @Redirect(method = "frozenTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128454_(Ljava/lang/String;)J", remap = false), remap = false, require = 0)
    private static long saodg$freezeRead(CompoundTag data, String key, LivingEntity target) { return key.equals("SaoFrozenUntil") && !SaoSkillHooks.boundEffect(target, "profession_freeze") ? Long.MIN_VALUE : data.getLong(key); }
    @Redirect(method = "frozenTick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/Professions;hit(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/LivingEntity;FII)V", remap = false), remap = false, require = 0)
    private static void saodg$frozenBurst(ServerPlayer source, LivingEntity target, float damage, int fire, int freeze) { SaoStatusHooks.frozenBurst(source, target, damage, fire, freeze); }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20254_(I)V", remap = false), remap = false, require = 0)
    private static void saodg$fire(LivingEntity target, int seconds, ServerPlayer source) { if (SaodgApi.canHarm(source, target)) { target.setSecondsOnFire(seconds); } }
    @Redirect(method = {"mage", "front"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$targetVelocity(LivingEntity target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "cast", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$selfVelocity(ServerPlayer target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "blink", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_6021_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$blink(ServerPlayer target, double x, double y, double z) { SaoSkillHooks.teleport(target, x, y, z); }
    @Redirect(method = "fire", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$queued(List<Object> shots, Object shot, ServerPlayer source, Vec3 point) { return SaoSkillHooks.queuedAt(source, shot, "fire", point) && shots.add(shot); }
    @Redirect(method = "projectiles", at = @At(value = "FIELD", target = "Lcn/blockforge/generated/mod1cab0b39/Professions$FireShot;target:Lnet/minecraft/world/phys/Vec3;", remap = false), remap = false, require = 0)
    private static Vec3 saodg$firePoint(@Coerce Object shot) { return SaoProfessionAreaHooks.firePoint(shot); }
    @Redirect(method = "projectiles", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/Professions;area(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/phys/Vec3;DFII)V", remap = false), remap = false, require = 0)
    private static void saodg$fireArea(ServerPlayer source, Vec3 point, double radius, float damage, int fire, int freeze) { SaoProfessionAreaHooks.fire(source, point, radius, damage, fire, freeze); }
    @Redirect(method = "projectiles", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/Professions;fx(Lnet/minecraft/server/level/ServerPlayer;Ljava/lang/String;Ljava/lang/String;IIFLnet/minecraft/world/phys/Vec3;I)V", remap = false), remap = false, require = 0)
    private static void saodg$fireFx(ServerPlayer source, String model, String animation, int kind, int duration, float scale, Vec3 point, int target) {
        if (SaoProfessionAreaHooks.fireAllowed(source, point)) { cn.saodg.integration.sao.SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.Professions", "fx", new Class<?>[] {ServerPlayer.class, String.class, String.class, int.class, int.class, float.class, Vec3.class, int.class}, source, model, animation, kind, duration, scale, point, target); }
    }
    @Redirect(method = "projectiles", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/Professions;sound(Lnet/minecraft/server/level/ServerPlayer;Ljava/lang/String;Ljava/lang/String;)V", remap = false), remap = false, require = 0)
    private static void saodg$fireSound(ServerPlayer source, String category, String sound) {
        if (SaoProfessionAreaHooks.fireAllowed(source)) { cn.saodg.integration.sao.SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.Professions", "sound", new Class<?>[] {ServerPlayer.class, String.class, String.class}, source, category, sound); }
    }
    @Redirect(method = "projectiles", at = @At(value = "INVOKE", target = "Ljava/util/List;set(ILjava/lang/Object;)Ljava/lang/Object;", remap = false), remap = false, require = 0)
    private static Object saodg$replace(List<Object> shots, int index, Object next, MinecraftServer server) { Object previous = shots.set(index, next); SaoSkillHooks.replaced(server, previous, next); return previous; }
    @Inject(method = "projectiles", at = @At("HEAD"), remap = false, require = 0)
    private static void saodg$queueScope(MinecraftServer server, CallbackInfo callback) {
        SaoProfessionAreaHooks.beginFire(server, SHOTS);
        for (Iterator<Object> iterator = SHOTS.iterator(); iterator.hasNext();) {
            Object shot = iterator.next(); ServerPlayer caster = shot instanceof SaoFireShotAccess access ? server.getPlayerList().getPlayer(access.saodg$player()) : null;
            if (!SaoSkillHooks.queuedAllowed(server, shot, caster)) { iterator.remove(); SaoSkillHooks.removed(server, shot); }
        }
    }
    @Inject(method = "projectiles", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$prune(MinecraftServer server, CallbackInfo callback) { SaoProfessionAreaHooks.endFire(); }
}
