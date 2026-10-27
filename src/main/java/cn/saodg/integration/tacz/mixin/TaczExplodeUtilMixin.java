package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczHooks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.util.ExplodeUtil", remap = false)
public abstract class TaczExplodeUtilMixin {
    @Inject(method = "createExplosion", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$origin(Entity owner, Entity bullet, float power, float radius, boolean knockback, boolean destroy, Vec3 center, CallbackInfo callback) { if (!TaczHooks.explosionStart(bullet, center)) { callback.cancel(); } }
    @ModifyVariable(method = "createExplosion", at = @At("HEAD"), argsOnly = true, ordinal = 1, remap = false, require = 0)
    private static boolean saodg$keepBlocks(boolean destroy, Entity owner, Entity bullet, float power, float radius, boolean knockback, boolean originalDestroy, Vec3 center) { return !TaczHooks.scoped(bullet) && destroy; }
}
