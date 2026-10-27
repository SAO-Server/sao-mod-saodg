package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.ProjectileDebits;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TridentItem.class)
public abstract class TridentDebitMixin {
    @Inject(method = "releaseUsing", at = @At("HEAD"), cancellable = true)
    private void saodg$before(ItemStack item, Level level, LivingEntity actor, int remaining, CallbackInfo callback) { if (!ProjectileDebits.before(item, level, actor)) { callback.cancel(); } }
    @Inject(method = "releaseUsing", at = @At("RETURN"))
    private void saodg$after(ItemStack item, Level level, LivingEntity actor, int remaining, CallbackInfo callback) { ProjectileDebits.after(); }
}
