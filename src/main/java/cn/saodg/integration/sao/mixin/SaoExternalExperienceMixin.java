package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoAreaHooks;
import cn.saodg.integration.sao.SaoExperienceHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.ExternalKillXp", remap = false)
public abstract class SaoExternalExperienceMixin {
    @Redirect(method = "onDeath", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/PlayerData;xp(Lnet/minecraft/server/level/ServerPlayer;I)V", remap = false), remap = false, require = 0)
    private static void saodg$originalAward(ServerPlayer source, int amount, LivingDeathEvent event) { SaoExperienceHooks.nativeAward(source, amount, event); }

    @Redirect(method = "onDeath", at = @At(value = "INVOKE", target = "Lcn/blockforge/generated/mod1cab0b39/ExternalKillXp;note(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/Mob;I)V", remap = false), remap = false, require = 0)
    private static void saodg$deferredNotice(ServerPlayer source, Mob victim, int amount, LivingDeathEvent event) {
        if (!SaoExperienceHooks.scoped(event)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.ExternalKillXp", "note", new Class<?>[] {ServerPlayer.class, Mob.class, int.class}, source, victim, amount); }
    }
}
