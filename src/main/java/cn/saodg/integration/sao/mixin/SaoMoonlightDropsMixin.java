package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoHookStatus;
import cn.saodg.integration.sao.SaoManagedDropHooks;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.MoonlightCrystalDrops", remap = false)
public abstract class SaoMoonlightDropsMixin {
    @Inject(method = "onDeath", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$managedLootPolicy(LivingDeathEvent event, CallbackInfo callback) {
        SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.MoonlightCrystalDrops", "HOOK_OBSERVED");
        if (SaoManagedDropHooks.suppress(event)) { callback.cancel(); }
    }
}
