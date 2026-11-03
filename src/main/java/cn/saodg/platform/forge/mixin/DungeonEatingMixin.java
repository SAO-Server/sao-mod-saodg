package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.DungeonNutrition;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class DungeonEatingMixin {
    @Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
    private void saodg$eatWhileFull(boolean alwaysEat, CallbackInfoReturnable<Boolean> callback) {
        if (DungeonNutrition.active((Player) (Object) this)) { callback.setReturnValue(true); }
    }
}
