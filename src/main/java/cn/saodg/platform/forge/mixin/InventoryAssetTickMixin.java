package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Guard all inventory callbacks without depending on loader-specific tick internals. */
@Mixin(Inventory.class)
public abstract class InventoryAssetTickMixin {
    @Shadow @Final public Player player;
    @Unique private boolean saodg$guardedTick;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void saodg$guardInventoryTick(CallbackInfo callback) {
        if (saodg$guardedTick) { return; }
        callback.cancel();
        AssetGuard.runAutomatic(player, () -> {
            saodg$guardedTick = true;
            try { ((Inventory) (Object) this).tick(); }
            finally { saodg$guardedTick = false; }
        });
    }
}
