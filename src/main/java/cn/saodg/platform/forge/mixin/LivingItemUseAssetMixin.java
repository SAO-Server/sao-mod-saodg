package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An already loaded use action cannot consume or release an item while its assets await confirmation. */
@Mixin(LivingEntity.class)
public abstract class LivingItemUseAssetMixin {
    @Shadow protected abstract void updateUsingItem(ItemStack stack);

    @Inject(method = {"startUsingItem", "updatingUsingItem", "updateUsingItem", "completeUsingItem", "releaseUsingItem", "stopUsingItem"}, at = @At("HEAD"), cancellable = true)
    private void saodg$beforeItemUse(CallbackInfo callback) {
        if ((Object) this instanceof Player player && AssetGuard.frozen(player)) { callback.cancel(); }
    }

    @Redirect(method = "updatingUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;updateUsingItem(Lnet/minecraft/world/item/ItemStack;)V"))
    private void saodg$useTick(LivingEntity actor, ItemStack stack) {
        if (actor instanceof Player player) { AssetGuard.runAutomatic(player, () -> updateUsingItem(stack)); }
        else { updateUsingItem(stack); }
    }
}
