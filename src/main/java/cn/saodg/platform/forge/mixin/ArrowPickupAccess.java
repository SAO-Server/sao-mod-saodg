package cn.saodg.platform.forge.mixin;

import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractArrow.class)
public interface ArrowPickupAccess {
    @Invoker("getPickupItem") ItemStack saodg$pickupItem();
    @Accessor("inGround") boolean saodg$inGround();
    @Accessor("shakeTime") int saodg$shakeTime();
}
