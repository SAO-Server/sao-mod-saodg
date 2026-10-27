package cn.saodg.integration.sao.mixin;

import cn.saodg.application.ProjectileEffectScope;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Supplier;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.SaoNetwork", remap = false)
public abstract class SaoProjectileFxMixin {
    @Redirect(method = "blade", at = @At(value = "INVOKE", target = "Lnet/minecraftforge/network/PacketDistributor;with(Ljava/util/function/Supplier;)Lnet/minecraftforge/network/PacketDistributor$PacketTarget;", remap = false), remap = false, require = 0)
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static PacketDistributor.PacketTarget saodg$recipients(PacketDistributor distributor, Supplier original, ServerPlayer source) {
        Entity actual = ProjectileEffectScope.source(source);
        return actual == source ? distributor.with(original) : PacketDistributor.TRACKING_ENTITY.with(() -> actual);
    }
}
