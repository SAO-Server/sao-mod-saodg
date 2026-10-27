package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczOrigins;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.api.util.LuaEntityAccessor", remap = false)
public abstract class TaczLuaEntityMixin {
    @Shadow(remap = false) @Final private LivingEntity entity;
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$selfDamage(float amount, CallbackInfoReturnable<Boolean> callback) { if (!TaczOrigins.selfDamage(this, entity)) { callback.setReturnValue(false); } }
}
