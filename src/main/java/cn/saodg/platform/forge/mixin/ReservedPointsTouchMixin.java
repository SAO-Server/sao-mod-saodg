package cn.saodg.platform.forge.mixin;

import cn.saodg.application.PointsExperienceSettlement;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class ReservedPointsTouchMixin {
    @Inject(method = "touch", at = @At("HEAD"), cancellable = true)
    private void saodg$holdReservedPointsPickup(Entity entity, CallbackInfo callback) {
        if (PointsExperienceSettlement.holdReservedSource(entity)) { callback.cancel(); }
    }
}
