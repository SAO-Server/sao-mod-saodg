package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoRescueHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No static dependency on SAO. A different class binary never receives this local-slot hook. */
@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.SocialSystem", remap = false)
public abstract class SaoRescueMixin {
    @ModifyVariable(method = "tickDowned", at = @At("STORE"), index = 7, remap = false, require = 0)
    private static ServerPlayer saodg$filterRescuer(ServerPlayer candidate, ServerPlayer rescued, CompoundTag data) {
        return SaoRescueHooks.filter(candidate, rescued);
    }
    @Inject(method = "tickDowned", at = @At(value = "INVOKE",
            target = "Lcn/blockforge/generated/mod1cab0b39/SocialSystem;addCoins(Lnet/minecraft/world/entity/player/Player;I)V"),
            remap = false, require = 0)
    private static void saodg$confirmedNativeBranch(ServerPlayer rescued, CompoundTag data, CallbackInfo callback) {
        SaoRescueHooks.success(rescued, data);
    }
}
