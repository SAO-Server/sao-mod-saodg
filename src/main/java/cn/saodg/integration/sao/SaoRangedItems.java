package cn.saodg.integration.sao;

import net.minecraft.world.item.ItemStack;

/** Core and Archer bows use ordinary Arrow payloads and pass through BowItem's release hooks. */
public final class SaoRangedItems {
    public static boolean bow(ItemStack stack) {
        return stack != null && !stack.isEmpty() && SaoCoreApiBridge.isCoreBow(stack);
    }

    private SaoRangedItems() {}
}
