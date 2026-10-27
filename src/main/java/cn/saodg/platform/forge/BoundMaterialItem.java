package cn.saodg.platform.forge;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** A horizontal-content material, not a native currency or an equipment-stat modifier. */
public final class BoundMaterialItem extends Item {
    public BoundMaterialItem(Properties properties) { super(properties); }
    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flags) {
        super.appendHoverText(stack, level, lines, flags);
        var owner = BoundMaterialPolicy.owner(stack);
        lines.add(Component.translatable(owner == null ? "saodg.material.unbound" : "saodg.material.bound", owner == null ? "" : owner.toString().substring(0, 8)));
        lines.add(Component.translatable("saodg.material.use_hint"));
    }
}
