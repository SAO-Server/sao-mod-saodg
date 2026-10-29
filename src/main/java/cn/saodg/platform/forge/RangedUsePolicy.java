package cn.saodg.platform.forge;

import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Match the concrete projectile types whose lifecycle is implemented; checking ammunition never consumes it. */
public final class RangedUsePolicy {
    public static boolean ranged(ItemStack item) { return item.is(Items.BOW) || item.is(Items.CROSSBOW) || item.is(Items.TRIDENT)
            || cn.saodg.integration.sao.SaoRangedItems.bow(item) || cn.saodg.integration.tacz.TaczHooks.gun(item); }
    private static boolean arrow(ItemStack item) { return item.is(Items.ARROW) || item.is(Items.TIPPED_ARROW) || item.is(Items.SPECTRAL_ARROW); }
    public static boolean ammunition(Player player, ItemStack weapon) {
        if (cn.saodg.integration.tacz.TaczHooks.gun(weapon)) { return true; } // TACZ validates and consumes its own magazine/inventory ammunition.
        if (weapon.is(Items.TRIDENT)) { return true; }
        if (weapon.is(Items.CROSSBOW) && CrossbowItem.isCharged(weapon)) {
            var tag = weapon.getTag(); if (tag == null || !tag.contains("ChargedProjectiles", Tag.TAG_LIST)) { return false; }
            var values = tag.getList("ChargedProjectiles", Tag.TAG_COMPOUND); if (values.isEmpty() || values.size() > 3) { return false; }
            for (int index = 0; index < values.size(); index++) { if (!arrow(ItemStack.of(values.getCompound(index)))) { return false; } } return true;
        }
        ItemStack ammunition = player.getProjectile(weapon); return ammunition.isEmpty() || arrow(ammunition);
    }
    private RangedUsePolicy() {}
}
