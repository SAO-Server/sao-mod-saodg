package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.BoundMaterialPolicy;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
public abstract class BoundMaterialPickupMixin {
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void saodg$ownerPickup(Player player, CallbackInfo callback) {
        if (!player.level().isClientSide && !BoundMaterialPolicy.mayTake(player, ((ItemEntity) (Object) this).getItem())) { callback.cancel(); }
    }
}
