package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoIceBowHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.SaoEvents", remap = false)
public abstract class SaoIceHitMixin {
    @Redirect(method = "hurt", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/IceBowArts;arrowHit(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/projectile/AbstractArrow;)V", remap = false), remap = false, require = 0)
    private static void saodg$arrow(ServerPlayer source, LivingEntity target, AbstractArrow arrow) { SaoIceBowHooks.arrowHit(source, target, arrow); }
}
