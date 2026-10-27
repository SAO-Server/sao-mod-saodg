package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.ProjectileHooks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
public abstract class ProjectileOwnerMixin {
    @Inject(method = "setOwner(Lnet/minecraft/world/entity/Entity;)V", at = @At("TAIL"))
    private void saodg$observeOwner(Entity parent, CallbackInfo callback) { ProjectileHooks.ownerAssigned((Projectile) (Object) this, parent); }
}
