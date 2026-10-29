package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.ProjectileEffectScope;
import cn.saodg.integration.sao.SaoIceBowHooks;
import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.IceBowArts", remap = false)
public abstract class SaoIceBowMixin {
    @Shadow(remap = false) @Final private static List<Object> CASTS;
    @Shadow(remap = false) @Final private static Map<UUID, List<Object>> TRAILS;
    @Inject(method = "start", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$start(ServerPlayer source, int slot, boolean charged, CallbackInfo callback) { if (!SaoSkillHooks.cast(source)) { callback.cancel(); } }
    @Redirect(method = "start", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$cast(List<Object> list, Object record, ServerPlayer source) { return SaoIceBowHooks.castAdded(source, record) && list.add(record); }
    @Inject(method = "step", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$step(@Coerce Object record, ServerPlayer source, CallbackInfoReturnable<Object> callback) { if (!SaoIceBowHooks.castAllowed(source, record)) { callback.setReturnValue(null); } }
    @Inject(method = "step", at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$next(@Coerce Object record, ServerPlayer source, CallbackInfoReturnable<Object> callback) { SaoIceBowHooks.replaced(source, record, callback.getReturnValue(), false); }
    @Redirect(method = "step", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/IceBowArts;piercing(Lnet/minecraft/server/level/ServerPlayer;Lcn/blockforge/generated/mod1cab0b39/IceBowArts$Cast;)V", remap = false), remap = false, require = 0)
    private static void saodg$piercing(ServerPlayer source, @Coerce Object record) { SaoIceBowHooks.effect(source, record, "piercing"); }
    @Redirect(method = "step", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/IceBowArts;arrowRain(Lnet/minecraft/server/level/ServerPlayer;Lcn/blockforge/generated/mod1cab0b39/IceBowArts$Cast;I)V", remap = false), remap = false, require = 0)
    private static void saodg$rain(ServerPlayer source, @Coerce Object record, int age) { SaoIceBowHooks.effect(source, record, "arrowRain", age); }
    @Redirect(method = "step", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/IceBowArts;cage(Lnet/minecraft/server/level/ServerPlayer;Lcn/blockforge/generated/mod1cab0b39/IceBowArts$Cast;Z)V", remap = false), remap = false, require = 0)
    private static void saodg$cage(ServerPlayer source, @Coerce Object record, boolean strong) { SaoIceBowHooks.effect(source, record, "cage", strong); }
    @Redirect(method = "step", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/IceBowArts;dragonImpact(Lnet/minecraft/server/level/ServerPlayer;Lcn/blockforge/generated/mod1cab0b39/IceBowArts$Cast;Z)V", remap = false), remap = false, require = 0)
    private static void saodg$dragon(ServerPlayer source, @Coerce Object record, boolean strong) { SaoIceBowHooks.effect(source, record, "dragonImpact", strong); }
    @Redirect(method = "step", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/IceBowArts;area(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/phys/Vec3;DFI)V", remap = false), remap = false, require = 0)
    private static void saodg$burst(ServerPlayer source, Vec3 center, double radius, float damage, int slow, @Coerce Object record, ServerPlayer caster) {
        if (source == caster) { SaoIceBowHooks.area(source, record, center, radius, damage, slow); }
    }
    @Redirect(method = "startTrail", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$trail(List<Object> list, Object record, ServerPlayer source, AbstractArrow arrow) { return SaoIceBowHooks.trailAdded(source, arrow, record) && list.add(record); }
    @Inject(method = "tickTrails", at = @At("HEAD"), remap = false, require = 0)
    private static void saodg$checkTrails(ServerPlayer source, CallbackInfo callback) {
        var list = TRAILS.get(source.getUUID()); if (list != null) { list.removeIf(record -> !SaoIceBowHooks.trailAllowed(source, record)); }
    }
    @Redirect(method = "tickTrails", at = @At(value = "INVOKE", target = "Ljava/util/List;set(ILjava/lang/Object;)Ljava/lang/Object;", remap = false), remap = false, require = 0)
    private static Object saodg$trailNext(List<Object> list, int index, Object next, ServerPlayer source) { var previous = list.set(index, next); SaoIceBowHooks.replaced(source, previous, next, true); return previous; }
    @Inject(method = {"tick", "tickTrails"}, at = @At("RETURN"), remap = false, require = 0)
    private static void saodg$prune(ServerPlayer source, CallbackInfo callback) { SaoIceBowHooks.prune(source.server, CASTS, TRAILS); }
    @Inject(method = {"damage", "addFrost", "freeze"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$target(ServerPlayer source, LivingEntity target, CallbackInfo callback) { if (!SaodgApi.canHarm(source, target)) { callback.cancel(); } }
    @Inject(method = {"lambda$area$5", "lambda$dragonImpact$4", "lambda$cage$3", "lambda$piercing$1"}, at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void saodg$query(ServerPlayer source, LivingEntity target, CallbackInfoReturnable<Boolean> callback) { if (callback.getReturnValueZ() && !SaodgApi.canHarm(source, target)) { callback.setReturnValue(false); } }
    @Redirect(method = "damage", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
    @Redirect(method = {"piercing", "dragonImpact", "area", "freeze"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
    @Redirect(method = {"area", "addFrost", "freeze"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_284548_()Lnet/minecraft/server/level/ServerLevel;", remap = false), remap = false, require = 0)
    private static ServerLevel saodg$world(ServerPlayer source) { return ProjectileEffectScope.world(source); }
    @Redirect(method = {"addFrost", "freeze"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_9236_()Lnet/minecraft/world/level/Level;", remap = false), remap = false, require = 0)
    private static Level saodg$clock(ServerPlayer source) { return ProjectileEffectScope.world(source); }
    @Redirect(method = {"addFrost", "freeze"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128356_(Ljava/lang/String;J)V", remap = false), remap = false, require = 0)
    private static void saodg$write(CompoundTag data, String key, long until, ServerPlayer source, LivingEntity target) {
        String family = key.equals("IceFrostUntil") ? "ice_frost" : key.equals("IceFrozenUntil") ? "ice_freeze" : null;
        if (family == null || data == target.getPersistentData() && SaoSkillHooks.bindEffect(source, target, family)) { data.putLong(key, until); }
    }
    @Redirect(method = {"addFrost", "freeze"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128451_(Ljava/lang/String;)I", remap = false), remap = false, require = 0)
    private static int saodg$stacks(CompoundTag data, String key, ServerPlayer source, LivingEntity target) { return key.equals("IceFrostStacks") && !SaoSkillHooks.boundEffect(target, "ice_frost") ? 0 : data.getInt(key); }
}
