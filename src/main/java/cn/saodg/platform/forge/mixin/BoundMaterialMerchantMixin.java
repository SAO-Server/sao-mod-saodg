package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.BoundMaterialPolicy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MerchantOffer.class)
public abstract class BoundMaterialMerchantMixin {
    @Inject(method = {"satisfiedBy", "take"}, at = @At("HEAD"), cancellable = true)
    private void saodg$noMaterialPayment(ItemStack first, ItemStack second, CallbackInfoReturnable<Boolean> callback) {
        if (BoundMaterialPolicy.isMaterial(first) || BoundMaterialPolicy.isMaterial(second)) { callback.setReturnValue(false); }
    }
}
