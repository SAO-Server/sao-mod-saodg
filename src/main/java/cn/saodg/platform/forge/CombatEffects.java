package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/**
 * Sends combat presentation to members of one run. Clients with the optional effects channel draw it themselves;
 * others get short-lived vanilla particles that show the same zone and timing.
 */
public final class CombatEffects {
    /** Particle redraw cadence, in ticks since the windup began. */
    private static final int PARTICLE_INTERVAL = 4;
    /** How often a windup is repeated to clients that draw it, which is how they notice a server that runs slow. */
    public static final int RESYNC_INTERVAL = 5;
    private static final double RANGE = 64;
    private static int sequence;

    public static int nextId() { return sequence = sequence == Integer.MAX_VALUE ? 1 : sequence + 1; }
    public static List<ServerPlayer> audience(InstanceService.RuntimeRun run, ServerLevel level, Vec3 at) {
        return level == null ? List.of() : DungeonSounds.nearby(run, level, BlockPos.containing(at), RANGE);
    }

    public static void send(List<ServerPlayer> audience, CombatEffect effect) {
        boolean windup = effect.kind() == CombatEffect.Kind.WINDUP;
        for (var player : audience) {
            if (SaodgNetwork.shows(player, effect.kind())) {
                if (!windup || effect.elapsed() % RESYNC_INTERVAL == 0) { SaodgNetwork.send(player, effect); }
            } else if (!windup || effect.elapsed() % PARTICLE_INTERVAL == 0) { particles(player, effect); }
        }
    }
    /** Positioned, so players can hear which enemy is attacking and from where. */
    public static void sound(List<ServerPlayer> audience, Vec3 at, SoundEvent sound, float volume, float pitch) {
        if (audience.isEmpty()) { return; }
        var packet = new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.HOSTILE,
                at.x, at.y, at.z, volume, pitch, audience.get(0).getRandom().nextLong());
        for (var player : audience) { player.connection.send(packet); }
    }
    /**
     * One of this mod's own combat sounds for clients that draw the effects. Everyone else keeps the vanilla sound, or
     * hears nothing when {@code plain} is null. Sent by name, so a missing entry never blocks an older client from joining.
     */
    public static void sound(List<ServerPlayer> audience, Vec3 at, String cue, float volume, float pitch, SoundEvent plain, float plainVolume, float plainPitch) {
        var own = SoundEvent.createVariableRangeEvent(new net.minecraft.resources.ResourceLocation(cn.saodg.bootstrap.Saodg.MOD_ID, "combat_" + cue));
        sound(audience.stream().filter(SaodgNetwork::showsCombatEffects).toList(), at, own, volume, pitch);
        if (plain != null) { sound(audience.stream().filter(player -> !SaodgNetwork.showsCombatEffects(player)).toList(), at, plain, plainVolume, plainPitch); }
    }
    /**
     * How long a heavy swing takes to reach its loudest point: started this early, it peaks as the blow lands. A server that
     * has fallen behind sends it too early, so clients hold it back until their own warning is this close to full.
     */
    public static final int SWING_LEAD = 7;
    /** Name of that swing, see {@link #sound(List, Vec3, String, float, float, SoundEvent, float, float)}. */
    public static final String SWING = "swing_heavy";
    /** Stretches a one-second warning over the windup, within what still sounds natural: slower attacks also sound heavier. */
    public static float warningPitch(int windupTicks) { return Math.max(.7F, Math.min(1.2F, 20F / Math.max(1, windupTicks))); }
    /** A burst centred on an entity: arrival, boss phase change or a notable defeat. */
    public static void burst(InstanceService.RuntimeRun run, Entity entity, CombatEffect.Kind kind, CombatEffect.Style style, double radius, int ticks) {
        if (!(entity.level() instanceof ServerLevel level)) { return; }
        send(audience(run, level, entity.position()), new CombatEffect(kind, style, nextId(), entity.getId(), entity.position(), 0, 1,
                AttackZone.circle(radius), ticks, 0));
    }

    private static void particles(ServerPlayer player, CombatEffect effect) {
        Vec3 at = effect.origin();
        switch (effect.kind()) {
            case WINDUP -> {
                // Dust this small dies within a second, so the warning cannot outlive the hit; END_ROD lingered for three.
                // Same colours as the drawn zones: gold can be blocked, red cannot, cyan can be stopped.
                float heat = effect.elapsed() / (float) Math.max(1, effect.duration());
                var color = switch (effect.answer()) {
                    case INTERRUPT -> new Vector3f(.24F + .3F * heat, .80F + .1F * heat, 1);
                    case DODGE -> new Vector3f(1, .17F + .2F * heat, .24F); case BLOCK -> new Vector3f(1, .76F + .12F * heat, .22F);
                };
                var dust = new DustParticleOptions(color, .55F);
                for (double[] point : effect.zone().outline(.75)) { one(player, dust, effect.point(point[0], point[1]).add(0, .12, 0)); }
            }
            case IMPACT -> {
                double extent = effect.zone().extent();
                switch (effect.zone().shape()) {
                    case CIRCLE -> { one(player, ParticleTypes.EXPLOSION, at.add(0, .3, 0)); many(player, ParticleTypes.CRIT, at.add(0, .3, 0), 16, extent * .5, .1, .3); }
                    case CONE -> { for (int i = -1; i <= 1; i++) { one(player, ParticleTypes.SWEEP_ATTACK, effect.point(Math.sin(effect.zone().width() * i * .6) * extent * .6, Math.cos(effect.zone().width() * i * .6) * extent * .6).add(0, 1, 0)); } }
                    case LANE -> { for (int i = 1; i <= 4; i++) { many(player, ParticleTypes.CRIT, effect.point(0, extent * i / 4).add(0, .8, 0), 4, effect.zone().width() * .5, .3, .1); } }
                }
            }
            case BREAK -> many(player, ParticleTypes.ENCHANTED_HIT, at.add(0, 1.2, 0), 16, .35, .5, .4);
            case FADE -> {}
            case BLOCK -> many(player, ParticleTypes.CRIT, effect.point(0, .15), 12, .12, .2, .45);
            case SPAWN -> many(player, ParticleTypes.WITCH, at.add(0, .6, 0), 10, .3, .5, .05);
            case PHASE -> { one(player, ParticleTypes.FLASH, at.add(0, 1.2, 0)); many(player, effect.style() == CombatEffect.Style.ENRAGE ? ParticleTypes.FLAME : ParticleTypes.ENCHANTED_HIT, at.add(0, 1, 0), 40, .4, .6, .35); }
            case DEFEAT -> { one(player, ParticleTypes.FLASH, at.add(0, 1, 0)); many(player, ParticleTypes.CRIT, at.add(0, 1, 0), effect.style() == CombatEffect.Style.BOSS ? 60 : 20, .3, .6, .4); }
        }
    }
    private static void one(ServerPlayer player, ParticleOptions particle, Vec3 at) { many(player, particle, at, 1, 0, 0, 0); }
    private static void many(ServerPlayer player, ParticleOptions particle, Vec3 at, int count, double spread, double height, double speed) {
        player.serverLevel().sendParticles(player, particle, true, at.x, at.y, at.z, count, spread, height, spread, speed);
    }
    private CombatEffects() {}
}
