package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.BoundMaterialPolicy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Slot.class)
public abstract class BoundMaterialSlotMixin {
    @Inject(method = "mayPickup", at = @At("RETURN"), cancellable = true)
    private void saodg$ownerSlot(Player player, CallbackInfoReturnable<Boolean> callback) {
        if (player.level().isClientSide || !callback.getReturnValueZ()) { return; } var slot = (Slot) (Object) this;
        if (!BoundMaterialPolicy.mayTake(player, slot.getItem()) || slot instanceof MerchantResultSlot && BoundMaterialPolicy.contains(slot.container)) { callback.setReturnValue(false); }
    }
}
