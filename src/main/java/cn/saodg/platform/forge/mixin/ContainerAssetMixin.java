package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.BoundMaterialPolicy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class ContainerAssetMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void saodg$beforeClick(int slot, int button, ClickType type, Player player, CallbackInfo callback) {
        boolean bindingDenied = BoundMaterialPolicy.denyMenu(player, (AbstractContainerMenu) (Object) this, slot, button, type);
        if (AssetGuard.denyContainer(player, slot, type) || bindingDenied) {
            if (bindingDenied) { BoundMaterialPolicy.denied(player); }
            ((AbstractContainerMenu) (Object) this).broadcastFullState(); callback.cancel();
        }
    }
}
