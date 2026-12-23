package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.block.RewardChestBlock;
import cn.saodg.platform.forge.block.RewardChestTier;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/** Client-only, bounded decoration: no entities, terrain changes, block entities or continuous packets. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class RewardChestEffects {
    private static final int INTRO_TICKS = 16, OPEN_TICKS = 18;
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
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) { return; }
        var client = Minecraft.getInstance();
        if (client.level == null || client.level != observedLevel) { VISIBLE.clear(); observedLevel = client.level; return; }
        if (VISIBLE.isEmpty()) { return; }
        var camera = event.getCamera().getPosition(); var matrix = event.getPoseStack().last().pose(); long now = client.level.getGameTime(); float partial = event.getPartialTick();
        GlowShapes.draw(out -> {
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
                halo(out, matrix, position.subtract(camera).add(0, .04, 0), tier, size, (now - seen.since + partial) / INTRO_TICKS, opening, (now % 24000 + partial) * .012, fade);
            }
        });
    }

    private static void halo(BufferBuilder out, Matrix4f matrix, Vec3 at, RewardChestTier tier, double size, float age, float opening, double phase, float fade) {
        // Rarer chests take longer to arrive and stand under a taller light, so the tier reads before the colour does.
        float intro = Math.min(1, age / (1 + tier.ordinal() * .25F)), left = 1 - intro, eased = 1 - left * left * left; double grown = size * (.35 + .65 * eased);
        var color = cn.saodg.platform.forge.RewardChestScene.color(tier).getColor(); float glow = fade * eased, pulse = 1 + .1F * (float) Math.sin(phase * 3.2);
        GlowShapes.ring(out, matrix, at, 1.44 * grown, .11 * size, color, .72F * glow); GlowShapes.ring(out, matrix, at, 1.78 * grown, .06 * size, color, .62F * glow);
        GlowShapes.ring(out, matrix, at, 1.60 * grown, .55 * size, color, .13F * glow * pulse);
        GlowShapes.pillar(out, matrix, at, .95 * size, (1.6 + tier.ordinal() * 1.15) * eased, color, (.10F + .045F * tier.ordinal()) * glow * pulse);
        if (left > 0) { GlowShapes.pillar(out, matrix, at, 1.3 * size * left, 4 + tier.ordinal() * 1.5, color, .55F * left * fade); GlowShapes.ring(out, matrix, at, (1.8 + 1.8 * eased) * size, .3 * size, color, .7F * left * fade); }
        if (opening < 1) {
            float rest = 1 - opening; double wave = 1 - rest * rest * rest;
            GlowShapes.ring(out, matrix, at.add(0, .02, 0), (.6 + 3 * wave) * size, (.18 + .3 * opening) * size, color, .9F * rest * fade);
            GlowShapes.glow(out, matrix, at.add(0, 1.1 * size, 0), (1 + .8 * wave) * size, color, .7F * rest * rest * fade);
        }
        int count = 6 + tier.ordinal() * 2;
        for (int i = 0; i < count; i++) {
            double angle = phase + i * Math.PI * 2 / count;
            // Runic marks turn between the rings while their sparks drift the other way.
            for (int step = 0; step < 3; step++) { mark(out, matrix, at, angle + step * .035, .030, 1.50 * grown, 1.72 * grown, color, .55F * glow * (1 - step * .28F)); }
            double other = -phase * 1.4 + i * Math.PI * 2 / count;
            GlowShapes.glow(out, matrix, at.add(Math.cos(other) * 1.78 * grown, (.24 + Math.sin(phase * 2 + i * 1.7) * .09) * size, Math.sin(other) * 1.78 * grown), .13 * size, color, .85F * glow);
        }
    }
    private static void mark(BufferBuilder out, Matrix4f matrix, Vec3 at, double angle, double width, double inner, double outer, Vector3f color, float alpha) {
        double middle = (inner + outer) / 2;
        for (double edge : new double[] {inner, outer}) {
            for (int turn = 0; turn < 2; turn++) {
                double a = turn == 0 ? angle : angle + width, r = turn == 0 ? middle : edge; GlowShapes.vertex(out, matrix, at.x + Math.cos(a) * r, at.y, at.z + Math.sin(a) * r, color, turn == 0 ? alpha : 0);
                double b = turn == 0 ? angle + width : angle; GlowShapes.vertex(out, matrix, at.x + Math.cos(b) * r, at.y, at.z + Math.sin(b) * r, color, turn == 0 ? alpha : 0);
            }
        }
    }
    private RewardChestEffects() {}
}
