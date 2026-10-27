package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.ProjectileDebits;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CrossbowItem.class)
public abstract class CrossbowDebitMixin {
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void saodg$before(Level level, Player actor, InteractionHand hand, CallbackInfoReturnable<InteractionResultHolder<ItemStack>> callback) {
        if (!ProjectileDebits.before(actor.getItemInHand(hand), level, actor)) { callback.setReturnValue(InteractionResultHolder.fail(actor.getItemInHand(hand))); }
    }
    @Inject(method = "use", at = @At("RETURN"))
    private void saodg$after(Level level, Player actor, InteractionHand hand, CallbackInfoReturnable<InteractionResultHolder<ItemStack>> callback) { ProjectileDebits.after(); }
}
