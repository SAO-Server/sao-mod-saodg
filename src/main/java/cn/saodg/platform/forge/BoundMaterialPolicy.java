package cn.saodg.platform.forge;

import cn.saodg.domain.reward.MaterialBinding;
import cn.saodg.domain.reward.RewardPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.UUID;

/** Account-bound material metadata and known vanilla transfer/processing boundaries. No automatic adoption or deletion. */
public final class BoundMaterialPolicy {
    public static final String KEY = "saodg_bound_material";
    public static boolean isMaterial(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof BoundMaterialItem;
    }
    public static UUID owner(ItemStack stack) {
        if (!isMaterial(stack) || stack.getTag() == null || !stack.getTag().contains(KEY, Tag.TAG_COMPOUND)) { return null; }
        var binding = stack.getTag().getCompound(KEY);
        return binding.contains("schema", Tag.TAG_INT) && binding.getInt("schema") == 1 && binding.hasUUID("owner") ? binding.getUUID("owner") : null;
    }
    public static boolean mayTake(Player player, ItemStack stack) {
        if (!isMaterial(stack)) { return true; }
        UUID owner = owner(stack);
        return owner != null && player instanceof ServerPlayer source && source.server.isSameThread()
                && source.server.getPlayerList().getPlayer(source.getUUID()) == source && owner.equals(source.getUUID());
    }
    public static boolean contains(Container container) {
        if (container == null) { return false; }
        if (container.getContainerSize() > 4096) { return true; }
        for (int slot = 0; slot < container.getContainerSize(); slot++) { if (isMaterial(container.getItem(slot))) { return true; } }
        return false;
    }
    public static ItemStack reward(RewardPayload.Item item, UUID recipient) throws Exception {
        var key = new ResourceLocation(item.id());
        if (!ForgeRegistries.ITEMS.containsKey(key)) { throw new IllegalStateException("saodg.reward.invalid_item"); }
        ItemStack result = new ItemStack(ForgeRegistries.ITEMS.getValue(key));
        if (result.isEmpty()) { throw new IllegalStateException("saodg.reward.invalid_item"); }
        if (!item.tag().isEmpty()) { result.setTag(TagParser.parseTag(item.tag())); }
        if (isMaterial(result)) {
            if (item.boundTo() == null || !item.boundTo().equals(recipient) || !MaterialBinding.supports(item.id()) || result.getOrCreateTag().contains(KEY)) {
                throw new IllegalStateException("saodg.reward.invalid_binding");
            }
            var binding = new CompoundTag(); binding.putInt("schema", 1); binding.putUUID("owner", recipient); result.getOrCreateTag().put(KEY, binding);
        } else if (item.boundTo() != null) { throw new IllegalStateException("saodg.reward.invalid_binding"); }
        return result;
    }
    public static boolean denyMenu(Player player, AbstractContainerMenu menu, int slot, int button, ClickType type) {
        if (!(player instanceof ServerPlayer)) { return false; }
        var carried = menu.getCarried();
        if (isMaterial(carried) && !mayTake(player, carried)) { return !(slot == -999 && type == ClickType.PICKUP && !AssetGuard.denyDrop(player)); }
        if (slot >= 0 && slot < menu.slots.size()) {
            var selected = menu.slots.get(slot);
            if (isMaterial(selected.getItem()) && !mayTake(player, selected.getItem())) {
                return !(type == ClickType.THROW && selected.container == player.getInventory() && !AssetGuard.denyDrop(player));
            }
        }
        if (type == ClickType.SWAP && (button >= 0 && button < 9 || button == 40)) {
            var swapped = player.getInventory().getItem(button);
            if (isMaterial(swapped) && !mayTake(player, swapped)) { return true; }
        }
        if (menu instanceof MerchantMenu && menu.slots.size() >= 3 && (isMaterial(menu.slots.get(0).getItem()) || isMaterial(menu.slots.get(1).getItem()))) {
            return slot != 0 && slot != 1 || type == ClickType.PICKUP_ALL;
        }
        return false;
    }
    public static void denied(Player player) { player.displayClientMessage(Component.translatable("saodg.material.not_owner"), false); }
    private BoundMaterialPolicy() {}
}
