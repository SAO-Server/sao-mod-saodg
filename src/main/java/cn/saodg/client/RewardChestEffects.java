package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.block.RewardChestBlock;
import cn.saodg.platform.forge.block.RewardChestTier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/** Client-only, bounded decoration: no entities, terrain changes, block entities or continuous packets. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class RewardChestEffects {
    private static final int INTRO_TICKS = 16, OPEN_TICKS = 30;
    private static final double RANGE = 48, FADE_FROM = 38;
    private static final class Visible {
        final long since; long tick; int entityId = -1; Boolean open; int openedAt = -OPEN_TICKS;
        Visible(long now) { since = now; }
    }
    private static final Map<BlockPos, Visible> VISIBLE = new LinkedHashMap<>();
    private static Level observedLevel;

    public static void track(Level level, BlockPos at) {
        if (observedLevel != level) { VISIBLE.clear(); observedLevel = level; }
        VISIBLE.computeIfAbsent(at.immutable(), ignored -> new Visible(level.getGameTime())).tick = level.getGameTime();
        if (VISIBLE.size() > 32) { VISIBLE.remove(VISIBLE.keySet().iterator().next()); }
    }

    public static void track(cn.saodg.platform.forge.entity.DungeonRewardChest chest) {
        track(chest.level(), chest.blockPosition());
        var seen = VISIBLE.get(chest.blockPosition()); if (seen != null) { seen.entityId = chest.getId(); }
    }

    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() == observedLevel) { VISIBLE.clear(); observedLevel = null; }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var matrix = WorldStage.begin(event); if (matrix == null) { return; }
        var client = Minecraft.getInstance();
        if (client.level == null || client.level != observedLevel) { VISIBLE.clear(); observedLevel = client.level; return; }
        if (VISIBLE.isEmpty()) { return; }
        var camera = event.getCamera().getPosition(); long now = client.level.getGameTime(); float partial = event.getPartialTick(); int clock = cn.saodg.client.combat.CombatEffectsClient.clock();
        LightBrush.draw(matrix, brush -> {
            for (var iterator = VISIBLE.entrySet().iterator(); iterator.hasNext();) {
                var entry = iterator.next(); var at = entry.getKey(); var seen = entry.getValue();
                if (now - seen.tick > 200 || !client.level.hasChunkAt(at)) { iterator.remove(); continue; }
                RewardChestTier tier; boolean open; double size = 1; var position = Vec3.atBottomCenterOf(at);
                if (seen.entityId >= 0) {
                    if (!(client.level.getEntity(seen.entityId) instanceof cn.saodg.platform.forge.entity.DungeonRewardChest chest) || chest.isRemoved()) { iterator.remove(); continue; }
                    tier = chest.tier(); open = chest.open(); size = tier.scale() * .55; position = chest.position();
                } else {
                    var state = client.level.getBlockState(at); if (!state.is(SaodgRegistries.REWARD_CHEST.get())) { iterator.remove(); continue; }
                    tier = state.getValue(RewardChestBlock.TIER); open = state.getValue(RewardChestBlock.OPEN);
                }
                // A chest that was already open when it came into view has nothing to announce.
                if (open && Boolean.FALSE.equals(seen.open)) { seen.openedAt = clock; }
                seen.open = open;
                double distance = position.distanceTo(camera); if (distance > RANGE) { continue; }
                float fade = (float) Math.min(1, (RANGE - distance) / (RANGE - FADE_FROM));
                float opening = Math.min(1, (clock - seen.openedAt + partial) / OPEN_TICKS);
                halo(brush, position.subtract(camera).add(0, .04, 0), tier, size, (now - seen.since + partial) / INTRO_TICKS, opening, now % 24000 + partial, at.hashCode(), fade);
            }
        });
    }

    private static void halo(LightBrush brush, Vec3 at, RewardChestTier tier, double size, float age, float opening, float time, int seed, float fade) {
        // Rarer chests take longer to arrive and stand under a taller, fuller light, so the tier reads before the colour does.
        int rank = tier.ordinal(); float intro = Math.min(1, age / (1 + rank * .25F)), left = 1 - intro, eased = 1 - left * left * left; double grown = size * (.35 + .65 * eased);
        var color = cn.saodg.platform.forge.RewardChestScene.color(tier).getColor(); var bright = new Vector3f(color).lerp(new Vector3f(1, 1, 1), .45F); float glow = fade * eased;
        GlowPass.light(at.add(0, 1.1 * size, 0), (2.4 + .5 * rank) * size + .6, color, (.34 + .10 * rank) * glow * (.92 + .08 * Math.sin(time * .11 + seed)));
        // Light wells up out of the floor around the chest and drains back into the middle.
        brush.with(LightBrush.POOL, seed).flatDisc(at, (1.75 + .16 * rank) * grown, color, (.62F + .08F * rank) * glow);
        if (!LightBrush.detailed()) { brush.with(0, seed).flatRing(at, 1.5 * grown, .35 * size, color, .5F * glow); }
        brush.with(LightBrush.BEAM, seed + 3).beam(at, (.62 + .10 * rank) * size, (1.7 + rank * 1.25) * eased, color, (.34F + .11F * rank) * glow);
        if (rank >= 3) { brush.with(LightBrush.BEAM, seed + 9).beam(at, .30 * size, (3.4 + rank * 1.6) * eased, bright, .55F * glow); }
        if (left > 0) {
            // Arrival: a column that slams shut while its ring tears across the floor.
            brush.with(LightBrush.BEAM, seed + 5).beam(at, 1.5 * size * left, 4 + rank * 1.6, color, .95F * (float) Math.sqrt(left) * fade);
            brush.with(LightBrush.RING, seed + 1).flatRing(at.add(0, .02, 0), (.7 + 2.6 * eased) * size, (.25 + .3 * intro) * size, color, left * fade);
        }
        motes(brush, at, rank, size, time, seed, color, bright, glow);
        if (opening < 1) { open(brush, at, rank, size, opening * OPEN_TICKS, seed, color, bright, fade); }
    }
    /** Small lights that leave the floor one after another, curl around the chest and burn out above it. */
    private static void motes(LightBrush brush, Vec3 at, int rank, double size, float time, int seed, Vector3f color, Vector3f bright, float glow) {
        for (int i = 0, count = cn.saodg.client.combat.FxSettings.pieces(7 + rank * 4); i < count; i++) {
            double beat = time * (.011 + .004 * (i % 3)) + i * .618, share = beat - Math.floor(beat); var random = new java.util.Random((long) Math.floor(beat) * 7919 + i * 131L + seed);
            double angle = random.nextDouble() * Math.PI * 2, radius = (.55 + .95 * random.nextDouble()) * size, high = (1.1 + .45 * rank) * size * (.6 + .8 * random.nextDouble()), width = (.034 + .034 * random.nextDouble()) * size; float power = (float) (Math.sin(Math.PI * Math.sqrt(share)) * (.75 + .25 * Math.sin(time * .5 + i * 2))) * glow;
            brush.with(LightBrush.STREAK, i * 7).streak(path(at, angle, radius, high, Math.max(0, share - .05)), path(at, angle, radius, high, share), width * .2, width, share < .5 ? bright : color, power * .1F, power, i);
        }
    }
    private static Vec3 path(Vec3 at, double angle, double radius, double high, double share) {
        double turned = angle + share * 2.4, near = radius * (1 - .45 * share); return at.add(Math.cos(turned) * near, high * share * (.35 + .65 * share), Math.sin(turned) * near);
    }
    /**
     * The lid flies up. Everything that counts happens in the first five ticks: a white-hot core, blades of light through the
     * gap, a ring torn across the floor. Then sparks fall and the light drains. A common chest gives a pop, the rarest one
     * lights the room and pushes the air away.
     */
    private static void open(LightBrush brush, Vec3 at, int rank, double size, float age, int seed, Vector3f color, Vector3f bright, float fade) {
        double burst = 1 - Math.pow(1 - Math.min(1, age / 2.5), 3); float ebb = (float) Math.exp(-age * .13), hit = (float) Math.exp(-age * .42), left = Math.max(0, 1 - age / OPEN_TICKS), end = Math.min(1, left * 3) * fade, flash = .35F + .65F * cn.saodg.client.combat.FxSettings.flash(); var mouth = at.add(0, .8 * size, 0);
        GlowPass.light(mouth.add(0, .5 * size, 0), (3.6 + 1.25 * rank) * size + 1.4, color, ((1.7 + .32 * rank) * hit + (.55 + .16 * rank) * ebb) * end);
        if (rank >= 2 && age < 9) { GlowPass.warp(mouth, (.5 + (1.6 + .7 * rank) * (1 - Math.pow(1 - age / 9, 2.2))) * size, (2.4 * rank - 1.6) * Math.pow(1 - age / 9, 1.5)); }
        if (age < 9) {
            brush.with(LightBrush.ORB, seed).disc(mouth, (.95 + .38 * rank) * size * (.45 + .55 * burst), new Vector3f(color).lerp(new Vector3f(1, 1, 1), .30F), hit * end * flash);
            brush.with(LightBrush.RAYS, seed + 4).disc(mouth, (2.1 + .85 * rank) * size * (.4 + .6 * burst), bright, (float) Math.pow(hit, .7) * end * flash);
        }
        // Needles of light shoot out through the open lid. They widen towards the middle, run ahead of their own tail and are gone within half a second.
        var random = new java.util.Random(seed * 31L);
        for (int i = 0, blades = 6 + rank * 5; i < blades; i++) {
            double angle = (i + random.nextDouble() * .9) * Math.PI * 2 / blades, lean = .10 + .95 * random.nextDouble() * random.nextDouble(), length = (1.3 + 1.05 * rank) * size * (.35 + 1.05 * Math.pow(random.nextDouble(), 1.6)); float lasts = 4.5F + rank + 3 * random.nextFloat(), t = age - random.nextFloat() * 1.6F;
            // Draw every needle's width so its neighbors and the later sparks keep the same paths.
            double width = .6 + .8 * random.nextDouble();
            if (t <= 0 || t >= lasts) { continue; }
            var way = new Vec3(Math.cos(angle) * lean, 1, Math.sin(angle) * lean).normalize(); double share = t / lasts, tip = length * (1 - Math.pow(1 - Math.min(1, t / (lasts * .8)), 3)), root = tip * Math.pow(share, .8), middle = root + (tip - root) * .38, wide = (.055 + .026 * rank) * size * width * (1 - .7 * share); float power = (float) Math.pow(1 - share, .7) * end;
            brush.with(LightBrush.STREAK, seed + i * 7).streak(mouth.add(way.scale(root)), mouth.add(way.scale(middle)), .008, wide, i % 3 == 0 ? color : bright, power * .5F, power, i); brush.streak(mouth.add(way.scale(middle)), mouth.add(way.scale(tip)), wide, .004, color, power, power * .55F, i + .6);
        }
        brush.with(LightBrush.BEAM, seed + 7).beam(mouth, (.70 + .20 * rank) * size * burst * Math.pow(left, 1.3), (3.4 + 1.9 * rank) * burst, color, .95F * (float) Math.pow(left, .8) * fade);
        for (int ring = 0; ring < (rank >= 3 ? 2 : 1); ring++) {
            float t = age - ring * 2.5F; if (t <= 0 || t >= 11) { continue; } double out = 1 - Math.pow(1 - t / 11, 3); brush.with(LightBrush.RING, seed + 2 + ring).flatRing(at.add(0, .03, 0), (.6 + (2.8 + .75 * rank) * out) * size, (.20 + .5 * out) * size, ring == 0 ? color : bright, (float) Math.pow(1 - t / 11, 1.2) * fade);
        }
        for (int i = 0, count = cn.saodg.client.combat.FxSettings.pieces(16 + rank * 20); i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2, out = .03 + random.nextDouble() * (.10 + .02 * rank), up = .18 + random.nextDouble() * (.22 + .04 * rank); float lasts = OPEN_TICKS * (.45F + .55F * random.nextFloat()), t = age - random.nextFloat() * 1.5F; double width = (.026 + .034 * random.nextDouble()) * size; if (t <= 0 || t >= lasts) { continue; }
            var speed = new Vec3(Math.cos(angle) * out, up, Math.sin(angle) * out).scale(size); float share = t / lasts, power = (1 - share * share) * fade;
            brush.with(LightBrush.STREAK, i).streak(cn.saodg.client.combat.BlastLight.flight(mouth, speed, .026 * size, Math.max(0, t - 1.6), at.y), cn.saodg.client.combat.BlastLight.flight(mouth, speed, .026 * size, t, at.y), width * .15, width * (1 - share * .5), share < .35 ? bright : color, 0, power, i);
        }
    }
    private RewardChestEffects() {}
}
