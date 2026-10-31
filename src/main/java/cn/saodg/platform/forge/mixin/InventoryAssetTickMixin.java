package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import java.util.function.Consumer;

/** NeoForge 1.20.1 has separate inventory and armor callbacks; guard both. */
@Mixin(Inventory.class)
public abstract class InventoryAssetTickMixin {
    @Shadow @Final public Player player;

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;inventoryTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZ)V"))
    private void saodg$beforeItemTick(ItemStack stack, Level level, Entity owner, int slot, boolean selected) {
        AssetGuard.runAutomatic(player, () -> stack.inventoryTick(level, owner, slot, selected));
    }

    // Guard the armor iteration without depending on the synthetic lambda's runtime name.
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;forEach(Ljava/util/function/Consumer;)V", remap = false))
    private void saodg$beforeArmorTicks(NonNullList<ItemStack> armor, Consumer<ItemStack> action) {
        AssetGuard.runAutomatic(player, () -> armor.forEach(action));
    }
}
