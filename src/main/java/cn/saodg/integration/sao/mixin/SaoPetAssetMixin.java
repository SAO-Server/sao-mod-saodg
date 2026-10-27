package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoPetAssetHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Player-initiated mutations stop while assets are uncertain. Native death storage/recovery remains available. */
@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.PetSystem", remap = false)
public abstract class SaoPetAssetMixin {
    @Inject(method = {"summon", "heal"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$singlePlayerMutation(ServerPlayer player, CallbackInfo callback) {
        if (SaoPetAssetHooks.frozen(player)) { callback.cancel(); }
    }
    @Inject(method = {"select", "recall", "revive", "setMode"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$slotMutation(ServerPlayer player, int value, CallbackInfo callback) {
        if (SaoPetAssetHooks.frozen(player)) { callback.cancel(); }
    }
    @Inject(method = "feed", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$feed(ServerPlayer player, CompoundTag record, ItemStack stack, CallbackInfoReturnable<Boolean> callback) {
        if (SaoPetAssetHooks.frozen(player)) { callback.setReturnValue(false); }
    }
}
