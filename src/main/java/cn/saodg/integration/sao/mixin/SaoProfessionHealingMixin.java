package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Original r234 path, enabled only when the known balance owner is absent. */
@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.ProfessionExpansion", remap = false)
public abstract class SaoProfessionHealingMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_5634_(F)V", remap = false), remap = false, require = 0)
    private static void saodg$tickHeal(ServerPlayer target, float amount, ServerPlayer source, int role) { if (SaoSkillHooks.support(source, target)) { target.heal(amount); } }
    @Redirect(method = "shaman", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_5634_(F)V", remap = false), remap = false, require = 0)
    private static void saodg$shamanHeal(ServerPlayer target, float amount, ServerPlayer source, int slot, int age, net.minecraft.world.phys.Vec3 point) { if (SaoSkillHooks.support(source, target)) { target.heal(amount); } }
    @Redirect(method = "heal", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;m_5634_(F)V", remap = false), remap = false, require = 0)
    private static void saodg$partyHeal(ServerPlayer target, float amount, ServerPlayer source, net.minecraft.world.phys.Vec3 center, double radius, float scale) { if (SaoSkillHooks.support(source, target)) { target.heal(amount); } }
}
