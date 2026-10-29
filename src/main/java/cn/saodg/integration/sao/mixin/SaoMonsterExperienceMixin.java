package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoAreaHooks;
import cn.saodg.integration.sao.SaoExperienceHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Native SAO monsters use SaoEvents rather than ExternalKillXp. Eligibility/amount stay native. */
@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.SaoEvents", remap = false)
public abstract class SaoMonsterExperienceMixin {
    @Redirect(method = "death", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/PlayerData;xp(Lnet/minecraft/server/level/ServerPlayer;I)V", remap = false), remap = false, require = 0)
    private static void saodg$nativeMonsterXp(ServerPlayer source, int amount, LivingDeathEvent event) { SaoExperienceHooks.nativeAward(source, amount, event); }

    @Redirect(method = "death", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/PlayerData;give(Lnet/minecraft/server/level/ServerPlayer;Ljava/lang/String;I)V", remap = false), remap = false, require = 0)
    private static void saodg$managedExtraLoot(ServerPlayer source, String item, int count, LivingDeathEvent event) {
        if (!SaoExperienceHooks.scoped(event)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.PlayerData", "give", new Class<?>[]{ServerPlayer.class, String.class, int.class}, source, item, count); }
    }
}
