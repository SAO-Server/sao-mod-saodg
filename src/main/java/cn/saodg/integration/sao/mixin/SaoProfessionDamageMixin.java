package cn.saodg.integration.sao.mixin;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.Professions", remap = false)
public abstract class SaoProfessionDamageMixin {
    @Redirect(method = "hit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private static boolean saodg$hurt(LivingEntity target, DamageSource damage, float amount, ServerPlayer source, LivingEntity originalTarget, float base, int role, int slot) { return SaodgApi.canHarm(source, target) && target.hurt(damage, amount); }
}
