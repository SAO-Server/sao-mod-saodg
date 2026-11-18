package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoHookStatus;
import cn.saodg.integration.sao.StoryFloorAccess;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "local.sao.gameplay.WeaponAccess", remap = false)
public abstract class SaoStoryFloorAccessMixin {
    @Inject(method = "unlocked", at = @At("RETURN"), cancellable = true, remap = false, require = 1)
    private static void saodg$storyClear(Player player, CallbackInfoReturnable<Integer> result) {
        SaoHookStatus.binary("local.sao.gameplay.WeaponAccess", "HOOKS_OBSERVED");
        result.setReturnValue(StoryFloorAccess.unlocked(result.getReturnValueI(), player.getTags()));
    }
}
