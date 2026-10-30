package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonKey;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;

public final class DungeonKeyRenderer extends EntityRenderer<DungeonKey> {
    private final net.minecraft.client.renderer.entity.ItemRenderer items;
    public DungeonKeyRenderer(EntityRendererProvider.Context context) { super(context); items = context.getItemRenderer(); }
    @Override public void render(DungeonKey key, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float age = key.tickCount + partial;
        pose.pushPose(); pose.translate(0, .35 + Math.min(1, age / 12F) * .45 + Math.sin(age * .12) * .08, 0);
        pose.mulPose(Axis.YP.rotationDegrees(age * 3)); pose.scale(1.4F, 1.4F, 1.4F);
        items.renderStatic(key.getItem(), ItemDisplayContext.GROUND, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY, pose, buffers, key.level(), key.getId());
        pose.popPose(); super.render(key, yaw, partial, pose, buffers, light);
    }
    @Override public ResourceLocation getTextureLocation(DungeonKey key) { return TextureAtlas.LOCATION_BLOCKS; }
}
