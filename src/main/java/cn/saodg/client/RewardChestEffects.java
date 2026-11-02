package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.block.RewardChestBlock;
import cn.saodg.platform.forge.block.RewardChestTier;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.Map;

/** Client-only, bounded decoration: no entities, terrain changes, block entities or continuous packets. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class RewardChestEffects {
    private record Visible(long tick, int entityId) {}
    private static final Map<BlockPos, Visible> VISIBLE = new LinkedHashMap<>();
    private static Level observedLevel;

    public static void track(Level level, BlockPos at) {
        if (observedLevel != level) { VISIBLE.clear(); observedLevel = level; }
        VISIBLE.put(at.immutable(), new Visible(level.getGameTime(), -1));
        if (VISIBLE.size() > 32) { VISIBLE.remove(VISIBLE.keySet().iterator().next()); }
    }

    public static void track(cn.saodg.platform.forge.entity.DungeonRewardChest chest) {
        track(chest.level(), chest.blockPosition());
        VISIBLE.put(chest.blockPosition(), new Visible(chest.level().getGameTime(), chest.getId()));
    }

    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() == observedLevel) { VISIBLE.clear(); observedLevel = null; }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) { return; }
        var client = Minecraft.getInstance();
        if (client.level == null || client.level != observedLevel) { VISIBLE.clear(); observedLevel = client.level; return; }
        var camera = event.getCamera().getPosition(); var pose = event.getPoseStack();
        var buffers = client.renderBuffers().bufferSource(); var layer = RenderType.lightning();
        var iterator = VISIBLE.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next(); var at = entry.getKey();
            if (client.level.getGameTime() - entry.getValue().tick() > 200 || !client.level.hasChunkAt(at)) { iterator.remove(); continue; }
            RewardChestTier tier;
            var position = net.minecraft.world.phys.Vec3.atBottomCenterOf(at);
            boolean entityChest = entry.getValue().entityId() >= 0;
            if (entityChest) {
                if (!(client.level.getEntity(entry.getValue().entityId()) instanceof cn.saodg.platform.forge.entity.DungeonRewardChest chest) || chest.isRemoved()) { iterator.remove(); continue; }
                tier = chest.tier();
                position = chest.position();
            } else {
                if (!client.level.getBlockState(at).is(SaodgRegistries.REWARD_CHEST.get())) { iterator.remove(); continue; }
                tier = client.level.getBlockState(at).getValue(RewardChestBlock.TIER);
            }
            if (at.distToCenterSqr(camera) > 48 * 48) { continue; }
            var color = cn.saodg.platform.forge.RewardChestScene.color(tier).getColor();
            double phase = (client.level.getGameTime() + event.getPartialTick()) * .012;
            pose.pushPose(); pose.translate(position.x - camera.x, position.y + .04 - camera.y, position.z - camera.z);
            if (entityChest) { float size = tier.scale() * .55F; pose.scale(size, size, size); }
            var matrix = pose.last().pose(); var vertices = buffers.getBuffer(layer);
            ring(vertices, matrix, 1.44, .04, phase, color, 200);
            ring(vertices, matrix, 1.44, .13, phase, color, 35);
            ring(vertices, matrix, 1.78, .025, -phase, color, 160);
            ring(vertices, matrix, 1.78, .095, -phase, color, 25);
            int count = 6 + tier.ordinal() * 2;
            for (int i = 0; i < count; i++) {
                double angle = phase + i * Math.PI * 2 / count;
                double x = Math.cos(angle), z = Math.sin(angle);
                // A segmented runic inner band, plus hovering diamonds on the outer halo.
                quad(vertices, matrix, x * 1.48, 0, z * 1.48, x * 1.72, 0, z * 1.72,
                        Math.cos(angle + .045) * 1.72, 0, Math.sin(angle + .045) * 1.72,
                        Math.cos(angle + .045) * 1.48, 0, Math.sin(angle + .045) * 1.48, color, 200);
                double y = .22 + Math.sin(phase * 2 + i) * .08;
                diamond(vertices, matrix, x * 1.78, y, z * 1.78, .065, color);
            }
            pose.popPose();
        }
        buffers.endBatch(layer);
    }

    private static void ring(VertexConsumer out, Matrix4f matrix, double radius, double width, double phase, org.joml.Vector3f color, int alpha) {
        for (int i = 0; i < 96; i++) {
            double a = phase + i * Math.PI / 48, b = phase + (i + 1) * Math.PI / 48;
            double inner = radius - width / 2, outer = radius + width / 2;
            quad(out, matrix, Math.cos(a) * inner, 0, Math.sin(a) * inner, Math.cos(b) * inner, 0, Math.sin(b) * inner,
                    Math.cos(b) * outer, 0, Math.sin(b) * outer, Math.cos(a) * outer, 0, Math.sin(a) * outer, color, alpha);
        }
    }

    private static void diamond(VertexConsumer out, Matrix4f matrix, double x, double y, double z, double radius, org.joml.Vector3f color) {
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2, b = (i + 1) * Math.PI / 2;
            double ax = x + Math.cos(a) * radius, az = z + Math.sin(a) * radius;
            double bx = x + Math.cos(b) * radius, bz = z + Math.sin(b) * radius;
            quad(out, matrix, x, y + radius * 2, z, ax, y, az, bx, y, bz, x, y + radius * 2, z, color, 220);
            quad(out, matrix, x, y - radius * 2, z, bx, y, bz, ax, y, az, x, y - radius * 2, z, color, 170);
        }
    }

    private static void quad(VertexConsumer out, Matrix4f matrix, double ax, double ay, double az, double bx, double by, double bz,
                             double cx, double cy, double cz, double dx, double dy, double dz, org.joml.Vector3f color, int alpha) {
        vertex(out, matrix, ax, ay, az, color, alpha); vertex(out, matrix, bx, by, bz, color, alpha);
        vertex(out, matrix, cx, cy, cz, color, alpha); vertex(out, matrix, dx, dy, dz, color, alpha);
    }

    private static void vertex(VertexConsumer out, Matrix4f matrix, double x, double y, double z, org.joml.Vector3f color, int alpha) {
        out.vertex(matrix, (float) x, (float) y, (float) z).color((int) (color.x * 255), (int) (color.y * 255), (int) (color.z * 255), alpha).endVertex();
    }
    private RewardChestEffects() {}
}
