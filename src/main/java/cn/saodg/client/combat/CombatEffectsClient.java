package cn.saodg.client.combat;

import cn.saodg.client.ClientOptions;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Receives combat cues and runs them. Presentation only: it never moves, damages or targets anything. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CombatEffectsClient {
    private static final int MAX_CUES = 96, SHAKE_TICKS = 14, SHELL_TICKS = 9;
    private static final double SHAKE_RANGE = 20;
    private static final RandomSource RANDOM = RandomSource.create();
    static final Map<Integer, CombatCue> CUES = new LinkedHashMap<>();
    /** Shield growth per boss entity, previous and current tick, 0 absent to 1 complete. */
    static final Map<Integer, float[]> SHELLS = new HashMap<>();
    private static ClientLevel level;
    static int clock;
    private static int shakeStart;
    private static float shake;

    public static void receive(CombatEffect effect) {
        var client = Minecraft.getInstance(); if (client.level == null || client.player == null) { return; }
        observe(client.level);
        var cue = CUES.get(effect.id()); boolean fresh = cue == null || cue.effect.kind() != effect.kind();
        if (cue != null) { cue.apply(effect, clock); }
        else if (effect.kind() != CombatEffect.Kind.FADE) {
            if (CUES.size() >= MAX_CUES) { CUES.remove(CUES.keySet().iterator().next()); }
            cue = new CombatCue(effect, GroundPatches.sample(client.level, client.player, effect), clock); CUES.put(effect.id(), cue);
        }
        if (cue == null || !fresh) { return; }
        // A phase change cancels whatever the boss was winding up, without a separate message for it.
        if (effect.kind() == CombatEffect.Kind.PHASE || effect.kind() == CombatEffect.Kind.DEFEAT) {
            for (var other : CUES.values()) { if (other != cue && other.effect.entity() == effect.entity() && other.mode != CombatCue.Mode.ARRIVAL) { other.stop(clock); } }
        }
        burst(client.level, cue); shakeFor(client, effect);
    }
    private static void observe(ClientLevel current) {
        if (level != current) { level = current; CUES.clear(); SHELLS.clear(); shake = 0; }
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance(); observe(client.level);
        if (client.level == null || client.isPaused()) { return; }
        clock++;
        for (var iterator = CUES.values().iterator(); iterator.hasNext();) {
            var cue = iterator.next(); cue.expire(clock);
            if (cue.finished(clock)) { iterator.remove(); continue; }
            if (cue.mode == CombatCue.Mode.WINDUP) {
                Entity source = client.level.getEntity(cue.effect.entity());
                if (source != null && source.isAlive()) { cue.seenEntity = true; gather(client.level, cue, source); }
                else if (cue.seenEntity) { cue.stop(clock); }
            } else if (cue.mode == CombatCue.Mode.DASH) { dashDust(client.level, cue); }
        }
        List<Integer> shielded = new ArrayList<>();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof DungeonEnemy boss) || !boss.isAlive()) { continue; }
            if (boss.sentinelPhase() == 1) { shielded.add(boss.getId()); SHELLS.computeIfAbsent(boss.getId(), id -> new float[2]); }
            else if (boss.sentinelPhase() == 3 && clock % 2 == 0) { embers(client.level, boss); }
        }
        SHELLS.entrySet().removeIf(entry -> {
            float[] size = entry.getValue(); size[0] = size[1];
            size[1] = Math.max(0, Math.min(1, size[1] + (shielded.contains(entry.getKey()) ? 1F : -1.6F) / SHELL_TICKS));
            return size[0] <= 0 && size[1] <= 0;
        });
    }

    @SubscribeEvent public static void camera(ViewportEvent.ComputeCameraAngles event) {
        float age = clock - shakeStart + (float) event.getPartialTick(); if (shake <= 0 || age >= SHAKE_TICKS) { return; }
        float left = 1 - age / SHAKE_TICKS, strength = shake * left * left;
        event.setYaw(event.getYaw() + net.minecraft.util.Mth.sin(age * 2.1F) * .45F * strength);
        event.setPitch(event.getPitch() + net.minecraft.util.Mth.sin(age * 2.7F + 1) * .75F * strength);
        event.setRoll(event.getRoll() + net.minecraft.util.Mth.sin(age * 1.9F + 2) * .85F * strength);
    }
    /** Boss moments only. Scales with distance, the vanilla distortion slider and this mod's own option. */
    private static void shakeFor(Minecraft client, CombatEffect effect) {
        if (effect.style() == CombatEffect.Style.HEAVY || effect.style() == CombatEffect.Style.INTERRUPTIBLE || effect.style() == CombatEffect.Style.STARRED) { return; }
        float base = switch (effect.kind()) {
            case IMPACT -> effect.zone().shape() == AttackZone.Shape.CIRCLE ? 1 : .5F;
            case PHASE -> .8F; case DEFEAT -> 1; default -> 0;
        };
        double distance = client.player.position().distanceTo(effect.origin());
        float strength = (float) (base * Math.max(0, 1 - distance / SHAKE_RANGE) * client.options.screenEffectScale().get() * ClientOptions.CAMERA_SHAKE.get());
        if (strength > 0 && (strength >= shake || clock - shakeStart > SHAKE_TICKS / 2)) { shake = strength; shakeStart = clock; }
    }

    private static void burst(ClientLevel level, CombatCue cue) {
        var effect = cue.effect; var zone = effect.zone(); double extent = zone.extent(); boolean boss = effect.style() == CombatEffect.Style.BOSS;
        switch (effect.kind()) {
            case IMPACT -> {
                if (cue.mode == CombatCue.Mode.DASH) { return; }
                if (zone.shape() == AttackZone.Shape.CONE) {
                    for (int i = -1; i <= 1; i++) {
                        double angle = zone.width() * i * .6;
                        add(level, ParticleTypes.SWEEP_ATTACK, effect.point(Math.sin(angle) * extent * .6, Math.cos(angle) * extent * .6).add(0, boss ? 1.4 : 1, 0), Vec3.ZERO);
                    }
                }
                for (int i = 0; i < (boss ? 70 : 24); i++) {
                    var at = inside(zone); var outward = new Vec3(at[0], 0, at[1]).normalize();
                    debris(level, cue, at[0], at[1], outward.scale(.06 + RANDOM.nextDouble() * .1), .12 + RANDOM.nextDouble() * (boss ? .28 : .16));
                }
                if (boss && zone.shape() == AttackZone.Shape.CIRCLE) {
                    for (int i = 0; i < 28; i++) {
                        double angle = i * Math.PI / 14, x = Math.sin(angle), z = Math.cos(angle);
                        add(level, ParticleTypes.POOF, effect.point(x * extent * .35, z * extent * .35).add(0, cue.ground.height(0, 0) + .15, 0),
                                effect.point(x, z).subtract(effect.origin()).scale(.34));
                    }
                }
            }
            case BREAK -> spray(level, ParticleTypes.ELECTRIC_SPARK, chest(level, effect), 18, .5);
            case SPAWN -> { for (int i = 0; i < (boss ? 26 : 8); i++) { double angle = RANDOM.nextDouble() * Math.PI * 2;
                add(level, boss ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, effect.point(Math.sin(angle) * extent * .7, Math.cos(angle) * extent * .7).add(0, .1, 0), new Vec3(0, .05 + RANDOM.nextDouble() * .06, 0)); } }
            case PHASE -> {
                ParticleOptions particle = switch (effect.style()) { case ENRAGE -> ParticleTypes.FLAME; case SEAL -> ParticleTypes.REVERSE_PORTAL; default -> ParticleTypes.ELECTRIC_SPARK; };
                spray(level, particle, chest(level, effect), 60, effect.style() == CombatEffect.Style.ENRAGE ? .32 : .6);
            }
            case DEFEAT -> spray(level, boss ? ParticleTypes.END_ROD : new DustParticleOptions(new Vector3f(1, .82F, .35F), .8F), chest(level, effect), boss ? 46 : 14, boss ? .28 : .2);
            default -> {}
        }
    }
    /** Glyphs drawn into a cast that can still be stopped, denser as it completes. */
    private static void gather(ClientLevel level, CombatCue cue, Entity source) {
        if (cue.effect.style() != CombatEffect.Style.INTERRUPTIBLE) { return; }
        int count = cue.progress(clock, 0) > .5F ? 2 : 1;
        for (int i = 0; i < count; i++) {
            var from = new Vec3(RANDOM.nextGaussian(), RANDOM.nextGaussian() * .5, RANDOM.nextGaussian()).normalize().scale(1.4);
            add(level, ParticleTypes.ENCHANT, orb(source, 1), from);
        }
    }
    /** Where a cast's light gathers: just above the head. */
    static Vec3 orb(Entity source, float partial) { return source.getPosition(partial).add(0, source.getBbHeight() + .45, 0); }

    private static void dashDust(ClientLevel level, CombatCue cue) {
        double front = cue.progress(clock, 0) * cue.effect.zone().extent(); if (front > cue.effect.zone().extent()) { return; }
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 3; i++) { debris(level, cue, side * cue.effect.zone().width() * (.4 + RANDOM.nextDouble() * .4), front, new Vec3(side * .12, 0, -.04), .14 + RANDOM.nextDouble() * .12); }
            add(level, ParticleTypes.POOF, cue.effect.point(side * .35, front).add(0, .1, 0), cue.effect.point(side * .06, -.05).subtract(cue.effect.origin()));
        }
    }
    private static void embers(ClientLevel level, DungeonEnemy boss) {
        double angle = RANDOM.nextDouble() * Math.PI * 2, radius = boss.getBbWidth() * (.5 + RANDOM.nextDouble() * .5);
        add(level, RANDOM.nextInt(3) == 0 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, boss.position().add(Math.cos(angle) * radius, RANDOM.nextDouble() * boss.getBbHeight(), Math.sin(angle) * radius), new Vec3(0, .035, 0));
    }

    private static double[] inside(AttackZone zone) {
        double reach = Math.sqrt(RANDOM.nextDouble()) * zone.extent();
        return switch (zone.shape()) {
            case LANE -> new double[] {(RANDOM.nextDouble() * 2 - 1) * zone.width(), RANDOM.nextDouble() * zone.extent()};
            case CONE -> { double angle = (RANDOM.nextDouble() * 2 - 1) * zone.width(); yield new double[] {Math.sin(angle) * reach, Math.cos(angle) * reach}; }
            case CIRCLE -> { double angle = RANDOM.nextDouble() * Math.PI * 2; yield new double[] {Math.sin(angle) * reach, Math.cos(angle) * reach}; }
        };
    }
    /** Chips of the actual floor. {@code push} is in the zone's frame. */
    private static void debris(ClientLevel level, CombatCue cue, double side, double along, Vec3 push, double up) {
        var flat = cue.effect.point(side, along); double height = cue.ground.height(flat.x - cue.effect.origin().x, flat.z - cue.effect.origin().z);
        var at = BlockPos.containing(flat.x, flat.y + height - .05, flat.z); var state = level.getBlockState(at);
        if (state.getRenderShape() == RenderShape.INVISIBLE) { return; }
        var velocity = cue.effect.point(push.x, push.z).subtract(cue.effect.origin());
        // Added directly to keep the custom lighting, so the particle setting and vanilla's range are applied here.
        var client = Minecraft.getInstance(); var setting = client.options.particles().get(); var from = flat.add(0, height + .1, 0);
        if (setting == ParticleStatus.MINIMAL || setting == ParticleStatus.DECREASED && RANDOM.nextInt(3) == 0
                || client.gameRenderer.getMainCamera().getPosition().distanceToSqr(from) > 1024) { return; }
        client.particleEngine.add(new BlastChip(level, from, velocity.add(0, up, 0), state, at));
    }
    private static void spray(ClientLevel level, ParticleOptions particle, Vec3 at, int count, double speed) {
        for (int i = 0; i < count; i++) {
            var direction = new Vec3(RANDOM.nextGaussian(), RANDOM.nextGaussian() * .7 + .2, RANDOM.nextGaussian()).normalize();
            add(level, particle, at.add(direction.scale(.25)), direction.scale(speed * (.4 + RANDOM.nextDouble() * .6)));
        }
    }
    static Vec3 chest(ClientLevel level, CombatEffect effect) {
        Entity source = level.getEntity(effect.entity());
        return source == null ? effect.origin().add(0, 1.1, 0) : source.position().add(0, source.getBbHeight() * .6, 0);
    }
    /** Goes through the normal particle setting, so "Minimal" stays minimal. */
    private static void add(ClientLevel level, ParticleOptions particle, Vec3 at, Vec3 velocity) {
        level.addParticle(particle, at.x, at.y, at.z, velocity.x, velocity.y, velocity.z);
    }
    private CombatEffectsClient() {}
}
