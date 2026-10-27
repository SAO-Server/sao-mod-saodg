package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Forge's callback includes main inventory, armor and offhand item ticks. */
@Mixin(Inventory.class)
public abstract class InventoryAssetTickMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;onInventoryTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;II)V", remap = false))
    private void saodg$beforeItemTick(ItemStack stack, Level level, Player player, int slot, int selected) {
        AssetGuard.runAutomatic(player, () -> stack.onInventoryTick(level, player, slot, selected));
    }
}
