package cn.saodg.platform.forge.mixin;

import cn.saodg.application.InstanceService;
import cn.saodg.application.SkillMovementPolicy;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native companion follow/blink must be checked before the body's position changes. */
@Mixin(Entity.class)
public abstract class CompanionTeleportMixin {
    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void saodg$companionTeleport(double x, double y, double z, CallbackInfo callback) {
        var entity = (Entity) (Object) this;
        if (!(entity.level() instanceof ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer());
        if (service != null && service.companions().tracked(entity)
                && !SkillMovementPolicy.allowsCompanionTeleport(entity, new Vec3(x, y, z))) { callback.cancel(); }
    }
}
