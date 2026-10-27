package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoSpiritHooks;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.SpiritPets", remap = false)
public abstract class SaoSpiritSummonMixin {
    @Inject(method = "summon(Lnet/minecraft/server/level/ServerPlayer;IJ)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$summon(ServerPlayer player, int kind, long duration, CallbackInfo callback) {
        if (!SaoSpiritHooks.canSummon(player, duration)) { callback.cancel(); }
    }
}
