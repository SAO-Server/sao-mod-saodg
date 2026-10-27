package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoEpicHooks;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {"cn.blockforge.generated.mod1cab0b39.SaoEvents", "cn.blockforge.generated.mod1cab0b39.SaoNetwork"}, remap = false)
public abstract class SaoEpicEntryMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/EpicACGWeaponSkills;tick(Lnet/minecraft/server/level/ServerPlayer;)V", remap = false), remap = false, require = 0)
    private static void saodg$tick(ServerPlayer source) { SaoEpicHooks.tick(source); }
    @Redirect(method = "handleAction", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/EpicACGWeaponSkills;cast(Lnet/minecraft/server/level/ServerPlayer;)V", remap = false), remap = false, require = 0)
    private static void saodg$cast(ServerPlayer source) { SaoEpicHooks.cast(source); }
}
