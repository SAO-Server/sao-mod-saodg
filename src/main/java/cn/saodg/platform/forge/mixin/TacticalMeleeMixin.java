package cn.saodg.platform.forge.mixin;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tactical vanilla bodies use the same explicit telegraphs as custom dungeon enemies. */
@Mixin(Mob.class)
public abstract class TacticalMeleeMixin {
    @Inject(method = "doHurtTarget", at = @At("HEAD"), cancellable = true)
    private void saodg$tacticalMelee(Entity target, CallbackInfoReturnable<Boolean> callback) {
        var mob = (Mob) (Object) this;
        if (!(mob.level() instanceof ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer());
        if (service != null && service.encounters().enemyCombat().suppressesNativeMelee(mob)) { callback.setReturnValue(false); }
    }
}
