package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.integration.sao.SaoProfessionAreaHooks;
import cn.saodg.application.SkillAreaPolicy;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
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

import java.util.Map;
import java.util.UUID;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.ProfessionExpansion", remap = false)
public abstract class SaoProfessionExpansionMixin {
    @Shadow(remap = false) @Final private static Map<UUID, Object> TOTEMS;
    @Shadow(remap = false) @Final private static Map<UUID, Long> GUARDIANS;
    @Redirect(method = "paladin", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getPersistentData()Lnet/minecraft/nbt/CompoundTag;", remap = false), remap = false, require = 0)
    private static CompoundTag saodg$paladinTarget(LivingEntity target, ServerPlayer source) { return SaoSkillHooks.targetTag(source, target); }
    @Redirect(method = "paladin", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$paladinFreeze(CompoundTag data, String key, long until, ServerPlayer source) { if (!key.equals("SaoFrozenUntil") || SaoSkillHooks.bindTargetTag(source, data, "profession_freeze")) { data.putLong(key, until); } }
    @Redirect(method = "tick", at = @At(value = "FIELD", target = "Lcn/blockforge/generated/mod1cab0b39/ProfessionExpansion$Totem;position:Lnet/minecraft/world/phys/Vec3;", remap = false), remap = false, require = 0)
    private static Vec3 saodg$totemPoint(@Coerce Object record, ServerPlayer source) { return SaoProfessionAreaHooks.totemPoint(source, record); }
    @Redirect(method = "summoner", at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", remap = false), remap = false, require = 0)
    private static Object saodg$guardian(Map<UUID, Long> map, Object key, Object value, ServerPlayer source) {
        if (map == GUARDIANS) {
            if (!SaoSkillHooks.queued(source, value, "guardian")) { return map.get(key); }
            SaoSkillHooks.started(source, "guardian");
        }
        Object previous = map.put((UUID) key, (Long) value); if (previous != null) { SaoSkillHooks.removed(source.server, previous); } return previous;
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;", remap = false), remap = false, require = 0)
    private static Object saodg$passiveOrigin(Map<?, ?> map, Object key, ServerPlayer source, int role) {
        Object value = map.get(key);
        if (map == GUARDIANS && value instanceof Long until) {
            if (!SaoSkillHooks.followingQueuedAllowed(source, value)) { if (role != 4 || until <= source.level().getGameTime()) { GUARDIANS.remove(key); } return null; }
            if (role == 4 && until > source.level().getGameTime()) { SkillAreaPolicy.selectReleased(source, SkillAreaPolicy.captureReleased(source, source.position()), false); }
        } else if (map == TOTEMS) { SkillAreaPolicy.reset(source); }
        return value;
    }
    @Inject(method = "started", at = @At("HEAD"), remap = false, require = 0)
    private static void saodg$started(ServerPlayer player, int role, CallbackInfo callback) { SaoSkillHooks.started(player, "profession"); }
    @Inject(method = "castTick", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$origin(ServerPlayer player, int role, int slot, int age, Vec3 target, CallbackInfo callback) { if (!SaoSkillHooks.active(player, "profession")) { callback.cancel(); } }
    @Inject(method = "lambda$allies$1", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$ally(ServerPlayer source, Vec3 center, double radius, ServerPlayer candidate, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ() && !SaoSkillHooks.support(source, candidate)) { callback.setReturnValue(false); }
    }
    @Redirect(method = {"tick", "shaman", "heal"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_5634_(F)V", remap = false), remap = false, require = 0)
    private static void saodg$heal(ServerPlayer target, float amount, ServerPlayer source) { if (SaoSkillHooks.support(source, target)) { target.heal(amount); } }
    @Redirect(method = {"started", "tick", "shaman", "paladin", "buff"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(ServerPlayer target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = "samurai", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$targetMovement(LivingEntity target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "martial", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_20256_(Lnet/minecraft/world/phys/Vec3;)V", remap = false), remap = false, require = 0)
    private static void saodg$selfMovement(ServerPlayer target, Vec3 velocity, ServerPlayer source) { if (SaoSkillHooks.movement(source, target, velocity)) { target.setDeltaMovement(velocity); } }
    @Redirect(method = "placeTotem", at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", remap = false), remap = false, require = 0)
    private static Object saodg$totem(Map<UUID, Object> map, Object key, Object value, ServerPlayer source, Vec3 point) {
        if (!SaoSkillHooks.queuedAt(source, value, "totem", point)) { return map.get(key); }
        Object previous = map.put((UUID) key, value); if (previous != null) { SaoSkillHooks.removed(source.server, previous); } return previous;
    }
    @Inject(method = "tick", at = @At("HEAD"), remap = false, require = 0)
    private static void saodg$totemScope(ServerPlayer player, int role, CallbackInfo callback) {
        Object value = TOTEMS.get(player.getUUID());
        if (value != null && !SaoSkillHooks.queuedAllowed(player.server, value, player)) { TOTEMS.remove(player.getUUID()); SaoSkillHooks.removed(player.server, value); }
    }
    @Inject(method = "tick", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$prune(ServerPlayer player, int role, CallbackInfo callback) { SaoSkillHooks.prune(player.server, "totem", TOTEMS.values()); SaoSkillHooks.prune(player.server, "guardian", GUARDIANS.values()); }
    @Inject(method = "reset", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$reset(ServerPlayer player, CallbackInfo callback) { SaoSkillHooks.prune(player.server, "totem", TOTEMS.values()); SaoSkillHooks.prune(player.server, "guardian", GUARDIANS.values()); }
}
