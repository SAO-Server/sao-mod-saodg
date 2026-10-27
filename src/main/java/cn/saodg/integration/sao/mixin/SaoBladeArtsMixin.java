package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.integration.sao.SaoAreaHooks;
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

import java.util.UUID;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.BladeArts", remap = false)
public abstract class SaoBladeArtsMixin {
    @Redirect(method = "playerTick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/BlueRoseArts;tick(Lnet/minecraft/server/level/ServerPlayer;)V", remap = false), remap = false, require = 0)
    private static void saodg$roseTick(ServerPlayer source) { SaoAreaHooks.tickBlueRose(source); }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/BlueRoseArts;release(Lnet/minecraft/server/level/ServerPlayer;II)V", remap = false), remap = false, require = 0)
    private static void saodg$roseRelease(ServerPlayer source, int slot, int age) { SaoAreaHooks.releaseBlueRose(source, slot, age); }
    @Inject(method = "charge", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$charge(ServerPlayer player, int style, CallbackInfo callback) {
        if (!SaoSkillHooks.cast(player)) { callback.cancel(); } else { SaoSkillHooks.started(player, "combat"); }
    }
    @Inject(method = {"strike", "step"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$origin(ServerPlayer player, int style, int slot, CallbackInfo callback) { if (!SaoSkillHooks.active(player, "combat")) { callback.cancel(); } }
    @Inject(method = "damage", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$damage(LivingDamageEvent event, CallbackInfo callback) {
        var owner = event.getSource().getEntity(); var direct = event.getSource().getDirectEntity();
        if (owner instanceof ServerPlayer && !SaodgApi.canHarm(direct == null ? owner : direct, event.getEntity())) { callback.cancel(); }
    }
    @Inject(method = "lambda$step$1", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$stepTarget(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Inject(method = "lambda$spread$0", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$spreadTarget(LivingEntity primary, ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Redirect(method = "step", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_6021_(DDD)V", remap = false), remap = false, require = 0)
    private static void saodg$teleport(ServerPlayer source, double x, double y, double z) { SaoSkillHooks.teleport(source, x, y, z); }
    @Redirect(method = {"damage", "spread"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount) { return SaodgApi.canHarm(damage.getEntity(), target) && target.hurt(damage, amount); }
    @Redirect(method = "livingTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$scar(LivingEntity target, DamageSource damage, float amount) { return damage.getEntity() instanceof ServerPlayer player && SaoSkillHooks.boundDamage(player, target, "blade_scar") && target.hurt(damage, amount); }
    @Redirect(method = "strike", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$selfEffect(ServerPlayer target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "damage", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, LivingDamageEvent event) { return event.getSource().getEntity() instanceof ServerPlayer source && SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "damage", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$movement(LivingEntity target, Vec3 velocity, LivingDamageEvent event) { if (event.getSource().getEntity() instanceof ServerPlayer source && SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "damage", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128362_(Ljava/lang/String;Ljava/util/UUID;)V", remap = false), remap = false, require = 0)
    private static void saodg$scarOwner(CompoundTag data, String key, UUID owner, LivingDamageEvent event) {
        if (!key.equals("SaoScarOwner") || event.getSource().getEntity() instanceof ServerPlayer source && owner.equals(source.getUUID())
                && data == event.getEntity().getPersistentData() && SaoSkillHooks.bindEffect(source, event.getEntity(), "blade_scar")) { data.putUUID(key, owner); }
    }
    @Redirect(method = "damage", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$lock(CompoundTag data, String key, long until, LivingDamageEvent event) {
        if (!key.equals("SaoBladeLock") || event.getSource().getEntity() instanceof ServerPlayer source
                && data == event.getEntity().getPersistentData() && SaoSkillHooks.bindEffect(source, event.getEntity(), "blade_lock")) { data.putLong(key, until); }
    }
    @Redirect(method = "livingTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128454_(Ljava/lang/String;)J", remap = false), remap = false, require = 0)
    private static long saodg$lockTime(CompoundTag data, String key, LivingEntity target) {
        String family = switch (key) { case "SaoBladeLock" -> "blade_lock"; case "BlueRoseFrozenUntil" -> "rose_freeze"; case "RoseRootUntil" -> "rose_root"; default -> null; };
        return family != null && !SaoSkillHooks.boundEffect(target, family) ? Long.MIN_VALUE : data.getLong(key);
    }
    @Redirect(method = "livingTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128451_(Ljava/lang/String;)I", remap = false), remap = false, require = 0)
    private static int saodg$scarCount(CompoundTag data, String key, LivingEntity target) { return key.equals("SaoBlackScar") && !SaoSkillHooks.boundEffect(target, "blade_scar") ? 0 : data.getInt(key); }
}
