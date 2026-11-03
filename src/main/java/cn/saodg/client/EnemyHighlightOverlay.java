package cn.saodg.client;

import cn.saodg.platform.forge.InstanceServiceDimension;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/** Position-only fallback: no phantom entities, forced chunks, native AI or cross-instance tracking. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class EnemyHighlightOverlay {
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) { return; }
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.options.hideGui
                || !client.level.dimension().equals(InstanceServiceDimension.KEY)
                || net.minecraft.Util.getMillis() - ClientState.receivedAt() > 3000) { return; }
        var run = ClientState.data().getCompound("run");
        if (!run.hasUUID("id") || run.getBoolean("read_only")) { return; }
        var values = run.getList("enemy_highlights", Tag.TAG_COMPOUND);
        if (values.isEmpty()) { return; }
        var camera = event.getCamera().getPosition();
        RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc(); RenderSystem.disableDepthTest(); RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            var matrix = event.getPoseStack().last().pose();
            for (int i = 0; i < Math.min(64, values.size()); i++) {
                var value = values.getCompound(i); if (!value.hasUUID("id")) { continue; }
                var entity = client.level.getEntity(value.getInt("entity"));
                if (entity != null && entity.getUUID().equals(value.getUUID("id")) && entity.isCurrentlyGlowing()
                        && entity.distanceToSqr(client.player) < 48 * 48
                        && entity.shouldRenderAtSqrDistance(entity.distanceToSqr(client.player))) { continue; }
                var box = box(value); if (box == null) { continue; }
                // Compress camera-relative geometry into the view frustum; direction and angular size stay the same.
                // Keep the distant locator at least a few pixels wide so it does not disappear into subpixel lines.
                Vec3 center = box.getCenter().subtract(camera); double distance = center.length();
                double scale = Math.min(1, 96 / Math.max(1, distance));
                center = center.scale(scale);
                double half = Math.max(box.getXsize() * scale / 2, .006 * Math.min(distance, 96));
                double height = Math.max(box.getYsize() * scale / 2, half * 1.5);
                draw(buffer, matrix, new AABB(center.x - half, center.y - height, center.z - half,
                        center.x + half, center.y + height, center.z + half));
            }
            BufferUploader.drawWithShader(buffer.end());
        } finally { RenderSystem.depthMask(true); RenderSystem.enableDepthTest(); RenderSystem.disableBlend(); }
    }
    private static AABB box(CompoundTag tag) {
        double x = tag.getDouble("x"), y = tag.getDouble("y"), z = tag.getDouble("z");
        double maxX = tag.getDouble("max_x"), maxY = tag.getDouble("max_y"), maxZ = tag.getDouble("max_z");
        if (!Double.isFinite(x + y + z + maxX + maxY + maxZ) || maxX <= x || maxY <= y || maxZ <= z
                || maxX - x > 64 || maxY - y > 64 || maxZ - z > 64) { return null; }
        return new AABB(x, y, z, maxX, maxY, maxZ);
    }
    private static void draw(BufferBuilder out, Matrix4f matrix, AABB box) {
        double[] x = {box.minX, box.maxX}, y = {box.minY, box.maxY}, z = {box.minZ, box.maxZ};
        for (int a = 0; a < 2; a++) { for (int b = 0; b < 2; b++) {
            line(out, matrix, x[0], y[a], z[b], x[1], y[a], z[b]);
            line(out, matrix, x[a], y[0], z[b], x[a], y[1], z[b]);
            line(out, matrix, x[a], y[b], z[0], x[a], y[b], z[1]);
        } }
    }
    private static void line(BufferBuilder out, Matrix4f matrix, double x, double y, double z, double a, double b, double c) {
        out.vertex(matrix, (float) x, (float) y, (float) z).color(255, 205, 64, 230).endVertex();
        out.vertex(matrix, (float) a, (float) b, (float) c).color(255, 205, 64, 230).endVertex();
    }
    private EnemyHighlightOverlay() {}
}
