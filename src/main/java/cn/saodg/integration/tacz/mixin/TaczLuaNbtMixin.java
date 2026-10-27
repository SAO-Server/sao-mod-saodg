package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczOrigins;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.api.util.LuaNbtAccessor", remap = false)
public abstract class TaczLuaNbtMixin {
    @Inject(method = {"putInt", "putDouble", "putFloat", "putLong", "putString", "putBoolean", "putCompound"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$write(String key, CallbackInfo callback) { if (!TaczOrigins.mutableAccessor(this)) { callback.cancel(); } }
    @Inject(method = {"getCompound", "newCompoundTag"}, at = @At("RETURN"), remap = false, require = 0)
    private void saodg$child(CallbackInfoReturnable<Object> callback) { TaczOrigins.childAccessor(this, callback.getReturnValue()); }
    @Inject(method = "nbt", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void saodg$raw(CallbackInfoReturnable<CompoundTag> callback) { if (!TaczOrigins.mutableAccessor(this)) { callback.setReturnValue(callback.getReturnValue().copy()); } }
}
