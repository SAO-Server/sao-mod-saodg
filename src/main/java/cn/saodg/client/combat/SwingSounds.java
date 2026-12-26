package cn.saodg.client.combat;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.CombatEffects;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * A heavy swing is loudest a few ticks after it starts, so the server starts it that much before the blow. Those are the
 * server's ticks: when it runs slow the swing would be over long before anything lands. It therefore waits here until the
 * warning this client draws is as close to full, and is dropped when the attack ends first.
 */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
final class SwingSounds {
    private static final ResourceLocation SWING = new ResourceLocation(Saodg.MOD_ID, "combat_" + CombatEffects.SWING);
    private record Held(CombatCue windup, SoundEvent sound, SoundSource source, Vec3 at, float volume, float pitch) {}
    private static final List<Held> HELD = new ArrayList<>();

    /** Only swings the server sent come through here; the ones let go below are played directly. */
    @SubscribeEvent public static void hold(PlayLevelSoundEvent.AtPosition event) {
        if (!event.getLevel().isClientSide() || event.getSound() == null || !event.getSound().value().getLocation().equals(SWING)) { return; }
        var windup = windup(event.getPosition()); if (windup == null || windup.due(CombatEffectsClient.clock, CombatEffects.SWING_LEAD)) { return; }
        HELD.add(new Held(windup, event.getSound().value(), event.getSource(), event.getPosition(), event.getNewVolume(), event.getNewPitch())); event.setCanceled(true);
    }
    /** The swing with a cone in front of it whose attacker stands where the sound comes from. */
    private static CombatCue windup(Vec3 at) {
        CombatCue nearest = null; double best = 1.5;
        for (var cue : CombatEffectsClient.CUES.values()) {
            double away = cue.effect.origin().subtract(at).horizontalDistance();
            if (cue.mode == CombatCue.Mode.WINDUP && cue.effect.zone().shape() == AttackZone.Shape.CONE && away < best) { nearest = cue; best = away; }
        }
        return nearest;
    }
    static void tick(ClientLevel level, int clock) {
        HELD.removeIf(held -> {
            if (held.windup.mode != CombatCue.Mode.WINDUP) { return true; }
            if (!held.windup.due(clock, CombatEffects.SWING_LEAD)) { return false; }
            level.playLocalSound(held.at.x, held.at.y, held.at.z, held.sound, held.source, held.volume, held.pitch, false); return true;
        });
    }
    static void clear() { HELD.clear(); }
    private SwingSounds() {}
}
