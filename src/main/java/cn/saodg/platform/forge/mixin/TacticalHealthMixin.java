package cn.saodg.platform.forge.mixin;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe committed health changes; a cancelled hit cannot interrupt a cast. */
@Mixin(LivingEntity.class)
public abstract class TacticalHealthMixin {
    @Inject(method = "setHealth", at = @At("RETURN"))
    private void saodg$tacticalHealth(float requested, CallbackInfo callback) {
        var entity = (LivingEntity) (Object) this;
        if (!(entity instanceof Zombie) || !(entity.level() instanceof ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer());
        if (service != null) { service.encounters().enemyCombat().observeHealth(entity); }
    }
}
