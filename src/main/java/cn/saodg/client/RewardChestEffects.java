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
    private static final int INTRO_TICKS = 16, OPEN_TICKS = 26;
    private static final double RANGE = 48, FADE_FROM = 38;
    private static final class Visible {
        final long since; long tick; int entityId = -1; Boolean open; long openedAt = Long.MIN_VALUE;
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
        var camera = event.getCamera().getPosition(); long now = client.level.getGameTime(); float partial = event.getPartialTick();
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
                if (open && Boolean.FALSE.equals(seen.open)) { seen.openedAt = now; }
                seen.open = open;
                double distance = position.distanceTo(camera); if (distance > RANGE) { continue; }
                float fade = (float) Math.min(1, (RANGE - distance) / (RANGE - FADE_FROM));
                float opening = seen.openedAt == Long.MIN_VALUE ? 1 : Math.min(1, (now - seen.openedAt + partial) / OPEN_TICKS);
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
        for (int i = 0, count = Math.round((7 + rank * 4) * cn.saodg.client.combat.FxSettings.density()); i < count; i++) {
            double beat = time * (.011 + .004 * (i % 3)) + i * .618, share = beat - Math.floor(beat); var random = new java.util.Random((long) Math.floor(beat) * 7919 + i * 131L + seed);
            double angle = random.nextDouble() * Math.PI * 2, radius = (.55 + .95 * random.nextDouble()) * size, high = (1.1 + .45 * rank) * size * (.6 + .8 * random.nextDouble()), width = (.034 + .034 * random.nextDouble()) * size; float power = (float) (Math.sin(Math.PI * Math.sqrt(share)) * (.75 + .25 * Math.sin(time * .5 + i * 2))) * glow;
            brush.with(LightBrush.STREAK, i * 7).streak(path(at, angle, radius, high, Math.max(0, share - .05)), path(at, angle, radius, high, share), width * .2, width, share < .5 ? bright : color, power * .1F, power, i);
        }
    }
    private static Vec3 path(Vec3 at, double angle, double radius, double high, double share) {
        double turned = angle + share * 2.4, near = radius * (1 - .45 * share); return at.add(Math.cos(turned) * near, high * share * (.35 + .65 * share), Math.sin(turned) * near);
    }
    /** The lid flies up: shafts of light, a torn shock ring, and a fountain of sparks that falls back around the chest. */
    private static void open(LightBrush brush, Vec3 at, int rank, double size, float age, int seed, Vector3f color, Vector3f bright, float fade) {
        double burst = 1 - Math.pow(1 - Math.min(1, age / 4), 3); float ebb = (float) Math.exp(-age * .09), left = Math.max(0, 1 - age / OPEN_TICKS), flash = cn.saodg.client.combat.FxSettings.flash(); var mouth = at.add(0, .8 * size, 0);
        GlowPass.light(mouth.add(0, .4 * size, 0), (3.4 + .8 * rank) * size + 1, color, (1 + .2 * rank) * ebb * Math.min(1, left * 3) * fade);
        brush.with(LightBrush.RAYS, seed).disc(mouth, (2 + .4 * rank) * size * (.4 + .6 * burst), bright, ebb * Math.min(1, left * 3) * fade * (.4F + .6F * flash));
        brush.with(LightBrush.BEAM, seed + 7).beam(mouth, (.95 + .12 * rank) * size * burst * Math.pow(left, .8), (3.2 + 1.5 * rank) * burst, color, .95F * (float) Math.pow(left, .6) * fade);
        if (age < 12) { float rest = 1 - age / 12; brush.with(LightBrush.RING, seed + 2).flatRing(at.add(0, .03, 0), (.6 + 3.4 * (1 - Math.pow(rest, 3))) * size, (.22 + .4 * age / 12) * size, color, (float) Math.pow(rest, 1.3) * fade); }
        var random = new java.util.Random(seed * 31L);
        for (int i = 0, count = Math.round((22 + rank * 12) * cn.saodg.client.combat.FxSettings.density()); i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2, out = .02 + random.nextDouble() * .10, up = .16 + random.nextDouble() * .24; float lasts = OPEN_TICKS * (.45F + .55F * random.nextFloat()), t = age - random.nextFloat() * 2.5F; double width = (.026 + .032 * random.nextDouble()) * size; if (t <= 0 || t >= lasts) { continue; }
            var speed = new Vec3(Math.cos(angle) * out, up, Math.sin(angle) * out).scale(size); float share = t / lasts, power = (1 - share * share) * fade;
            brush.with(LightBrush.STREAK, i).streak(cn.saodg.client.combat.BlastLight.flight(mouth, speed, .026 * size, Math.max(0, t - 1.4), at.y), cn.saodg.client.combat.BlastLight.flight(mouth, speed, .026 * size, t, at.y), width * .15, width * (1 - share * .5), share < .35 ? bright : color, 0, power, i);
        }
    }
    private RewardChestEffects() {}
}
