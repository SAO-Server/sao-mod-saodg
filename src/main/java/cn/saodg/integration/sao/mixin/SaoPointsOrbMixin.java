package cn.saodg.integration.sao.mixin;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reserved native rewards cannot expire or be picked up while a durable settlement is pending. */
@Pseudo
@Mixin(targets = "local.sao.points.PointsOrb", remap = false)
public abstract class SaoPointsOrbMixin {
    @Inject(method = {"m_8119_", "m_6123_"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$settling(CallbackInfo callback) {
        var entity = (Entity) (Object) this;
        if (entity.level() instanceof ServerLevel level) {
            var runtime = InstanceService.find(level.getServer());
            if (runtime != null && runtime.pointsExperience() != null && runtime.pointsExperience().holdNative(entity)) { callback.cancel(); }
        }
    }
}
