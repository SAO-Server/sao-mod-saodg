package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerAssetPacketMixin {
    @Shadow public ServerPlayer player;
    @Inject(method = {"handleSetCreativeModeSlot", "handleContainerClick", "handleContainerButtonClick", "handlePlaceRecipe",
            "handleUseItem", "handleUseItemOn", "handleInteract", "handlePlayerAction", "handleContainerClose"},
            at = @At("HEAD"), cancellable = true)
    private void saodg$beforeAssetPacket(CallbackInfo callback) {
        // Vanilla schedules the handler again on the server thread. Inspect leases there.
        if (!player.server.isSameThread()) { return; }
        if (AssetGuard.frozen(player)) { callback.cancel(); }
    }
}
