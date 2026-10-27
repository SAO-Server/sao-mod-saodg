package cn.saodg.platform.forge.mixin;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppress this kill-score path only, never the victim's death or the separate native SAO XP event. */
@Mixin(ServerPlayer.class)
public abstract class DungeonKillScoreMixin {
    @Inject(method = "awardKillScore", at = @At("HEAD"), cancellable = true)
    private void saodg$legacyKills(Entity victim, int score, DamageSource source, CallbackInfo callback) { if (!SaodgApi.countsForLegacyKills(victim)) { callback.cancel(); } }
}
