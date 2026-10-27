package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.BreathArts", remap = false)
public abstract class SaoBreathArtsMixin {
    @Inject(method = "cast", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$cast(ServerPlayer player, int kind, int slot, CallbackInfo callback) { if (!SaoSkillHooks.cast(player)) { callback.cancel(); } }
    @Inject(method = "castProfession", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$profession(ServerPlayer player, int slot, CallbackInfo callback) { if (!SaoSkillHooks.cast(player)) { callback.cancel(); } }
    @Inject(method = "hit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$hit(ServerPlayer player, LivingEntity target, int kind, int slot, CallbackInfo callback) { if (!SaodgApi.canHarm(player, target)) { callback.cancel(); } }
    @Inject(method = "weaponHit", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$weaponHit(ServerPlayer player, LivingEntity target, int kind, CallbackInfo callback) { if (!SaodgApi.canHarm(player, target)) { callback.cancel(); } }
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$effect(LivingEntity target, MobEffectInstance effect, ServerPlayer source) { return SaoSkillHooks.effect(source, target, effect) && target.addEffect(effect); }
}
