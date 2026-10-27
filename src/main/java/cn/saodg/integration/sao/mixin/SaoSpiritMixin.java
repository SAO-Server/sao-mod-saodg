package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoSpiritHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.SaoMount", remap = false)
public abstract class SaoSpiritMixin {
    @Inject(method = "beginSpiritPet", at = @At("TAIL"), remap = false, require = 0)
    private void saodg$nativeBirth(ServerPlayer owner, long duration, CallbackInfo callback) { SaoSpiritHooks.born((Entity) (Object) this, owner, duration); }
    @Inject(method = "expireSpiritPet", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$preserveAssets(CallbackInfo callback) { if (!SaoSpiritHooks.allowEnd((Entity) (Object) this)) { callback.cancel(); } }
    @Inject(method = "expireSpiritPet", at = @At("TAIL"), remap = false, require = 0)
    private void saodg$nativeEnd(CallbackInfo callback) { SaoSpiritHooks.ended((Entity) (Object) this); }
}
