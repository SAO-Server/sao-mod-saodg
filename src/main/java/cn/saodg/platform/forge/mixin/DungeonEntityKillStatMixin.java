package cn.saodg.platform.forge.mixin;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Player.killedEntity awards the per-entity statistic separately from ServerPlayer.awardKillScore. */
@Mixin(Player.class)
public abstract class DungeonEntityKillStatMixin {
    @Inject(method = "killedEntity", at = @At("HEAD"), cancellable = true)
    private void saodg$entityStat(ServerLevel world, LivingEntity victim, CallbackInfoReturnable<Boolean> callback) {
        if (!SaodgApi.countsForLegacyKills(victim)) { callback.setReturnValue(true); }
    }
}
