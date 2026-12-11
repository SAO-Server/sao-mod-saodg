package cn.saodg.platform.forge.mixin;

import cn.saodg.application.PointsExperienceSettlement;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class ReservedPointsTickMixin {
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void saodg$holdReservedPointsTick(Entity entity, CallbackInfo callback) {
        if (PointsExperienceSettlement.holdReservedSource(entity)) { callback.cancel(); }
    }
}
