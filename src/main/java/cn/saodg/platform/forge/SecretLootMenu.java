package cn.saodg.platform.forge;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;
import java.util.function.Predicate;

/** Shared treasure is take-only; personal belongings never enter the cleanup domain. */
public final class SecretLootMenu extends ChestMenu {
    private final UUID run;
    private final Predicate<Player> allowed;
    public SecretLootMenu(int id, Inventory inventory, Container chest, UUID run, Predicate<Player> allowed) {
        super(MenuType.GENERIC_9x3, id, inventory, chest, 3);
        this.run = run; this.allowed = allowed;
        for (int index = 0; index < 27; index++) {
            var prior = slots.get(index);
            var slot = new Slot(chest, index, prior.x, prior.y) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public void onTake(Player player, ItemStack stack) {
                    super.onTake(player, stack);
                    if (AssetGuard.frozen(player)) { return; }
                    for (int at = 0; at < player.getInventory().getContainerSize(); at++) { SecretLootPolicy.release(player.getInventory().getItem(at), run); }
                    SecretLootPolicy.release(player.containerMenu.getCarried(), run);
                }
            };
            slot.index = index; slots.set(index, slot);
        }
    }
    @Override public boolean stillValid(Player player) { return allowed.test(player) && !AssetGuard.frozen(player) && super.stillValid(player); }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= 27 || !stillValid(player)) { return ItemStack.EMPTY; }
        var slot = slots.get(index); var stack = slot.getItem();
        if (stack.isEmpty()) { return ItemStack.EMPTY; }
        var before = stack.copy(); boolean generated = SecretLootPolicy.owned(stack, run);
        if (generated) { SecretLootPolicy.release(stack, run); }
        boolean moved = moveItemStackTo(stack, 27, slots.size(), true);
        if (generated && !stack.isEmpty()) { SecretLootPolicy.markGenerated(stack, run); }
        if (!moved) { return ItemStack.EMPTY; }
        if (stack.isEmpty()) { slot.set(ItemStack.EMPTY); } else { slot.setChanged(); }
        slot.onTake(player, stack);
        if (generated) { SecretLootPolicy.release(before, run); }
        return before;
    }
}
