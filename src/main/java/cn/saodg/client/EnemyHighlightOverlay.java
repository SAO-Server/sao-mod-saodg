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

import java.util.ArrayList;
import java.util.List;

/** Position-only fallback: no phantom entities, forced chunks, native AI or cross-instance tracking. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class EnemyHighlightOverlay {
    /** Farthest a locator is really placed. Kept short because shader packs apply their own fog by distance. */
    private static final double RANGE = 48;
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var matrix = WorldStage.begin(event); if (matrix == null) { return; }
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.options.hideGui
                || !InstanceServiceDimension.isDungeon(client.level.dimension())
                || net.minecraft.Util.getMillis() - ClientState.receivedAt() > 3000) { return; }
        var run = ClientState.data().getCompound("run");
        if (!run.hasUUID("id") || run.getBoolean("read_only")) { return; }
        var values = run.getList("enemy_highlights", Tag.TAG_COMPOUND);
        if (values.isEmpty()) { return; }
        var camera = event.getCamera().getPosition();
        var boxes = new ArrayList<AABB>();
        for (int i = 0; i < Math.min(64, values.size()); i++) {
            var value = values.getCompound(i); if (!value.hasUUID("id")) { continue; }
            var entity = client.level.getEntity(value.getInt("entity"));
            if (entity != null && entity.getUUID().equals(value.getUUID("id")) && entity.isCurrentlyGlowing()
                    && entity.distanceToSqr(client.player) < 48 * 48
                    && entity.shouldRenderAtSqrDistance(entity.distanceToSqr(client.player))) { continue; }
            var box = box(value); if (box != null) { boxes.add(box); }
        }
        var pose = new PoseStack(); pose.mulPoseMatrix(matrix); brackets(pose.last(), camera, boxes);
    }
    static void brackets(PoseStack.Pose pose, Vec3 camera, List<AABB> boxes) {
        if (boxes.isEmpty()) { return; }
        // Lines become camera-facing quads of either winding, so culling would drop some of them.
        RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc(); RenderSystem.disableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getRendertypeLinesShader); RenderSystem.lineWidth(2.25F);
        // The locator is drawn closer than it is, but still past a short view distance: without this the far ones take the fog's colour.
        float fog = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd(); RenderSystem.setShaderFogStart(Float.MAX_VALUE); RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
        try {
            var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
            for (var box : boxes) {
                // Compress camera-relative geometry into the view frustum; direction and angular size stay the same.
                // Keep the distant locator at least a few pixels wide so it does not disappear into subpixel lines.
                Vec3 center = box.getCenter().subtract(camera); double distance = center.length();
                double scale = Math.min(1, RANGE / Math.max(1, distance));
                center = center.scale(scale);
                double half = Math.max(box.getXsize() * scale / 2, .006 * Math.min(distance, RANGE));
                double height = Math.max(box.getYsize() * scale / 2, half * 1.5);
                draw(buffer, pose, new AABB(center.x - half, center.y - height, center.z - half,
                        center.x + half, center.y + height, center.z + half));
            }
            BufferUploader.drawWithShader(buffer.end());
        } finally { RenderSystem.setShaderFogStart(fog); RenderSystem.setShaderFogEnd(fogEnd); RenderSystem.lineWidth(1); RenderSystem.enableCull(); RenderSystem.depthMask(true); RenderSystem.enableDepthTest(); RenderSystem.disableBlend(); }
    }
    private static AABB box(CompoundTag tag) {
        double x = tag.getDouble("x"), y = tag.getDouble("y"), z = tag.getDouble("z");
        double maxX = tag.getDouble("max_x"), maxY = tag.getDouble("max_y"), maxZ = tag.getDouble("max_z");
        if (!Double.isFinite(x + y + z + maxX + maxY + maxZ) || maxX <= x || maxY <= y || maxZ <= z
                || maxX - x > 64 || maxY - y > 64 || maxZ - z > 64) { return null; }
        return new AABB(x, y, z, maxX, maxY, maxZ);
    }
    /** Corner brackets instead of a full cage: the enemy stays readable and overlapping boxes do not turn into a mesh. */
    private static void draw(BufferBuilder out, PoseStack.Pose pose, AABB box) {
        // Distant boxes are only a few pixels wide; let their arms meet so the marker does not break into dots.
        double apparent = box.getXsize() / Math.max(1.0E-3, box.getCenter().length()), arm = Math.max(.28, Math.min(.5, .58 - apparent * 4));
        double armX = box.getXsize() * arm, armY = box.getYsize() * arm, armZ = box.getZsize() * arm;
        for (int corner = 0; corner < 8; corner++) {
            int sx = (corner & 1) == 0 ? 1 : -1, sy = (corner & 2) == 0 ? 1 : -1, sz = (corner & 4) == 0 ? 1 : -1;
            double x = sx > 0 ? box.minX : box.maxX, y = sy > 0 ? box.minY : box.maxY, z = sz > 0 ? box.minZ : box.maxZ;
            line(out, pose, x, y, z, armX * sx, 0, 0); line(out, pose, x, y, z, 0, armY * sy, 0); line(out, pose, x, y, z, 0, 0, armZ * sz);
        }
    }
    private static void line(BufferBuilder out, PoseStack.Pose pose, double x, double y, double z, double dx, double dy, double dz) {
        float nx = (float) Math.signum(dx), ny = (float) Math.signum(dy), nz = (float) Math.signum(dz);
        out.vertex(pose.pose(), (float) x, (float) y, (float) z).color(255, 205, 64, 240).normal(pose.normal(), nx, ny, nz).endVertex();
        out.vertex(pose.pose(), (float) (x + dx), (float) (y + dy), (float) (z + dz)).color(255, 205, 64, 90).normal(pose.normal(), nx, ny, nz).endVertex();
    }
    private EnemyHighlightOverlay() {}
}
