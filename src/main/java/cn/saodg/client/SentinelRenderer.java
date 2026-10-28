package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

public final class SentinelRenderer extends MobRenderer<DungeonEnemy, SentinelModel> {
    private static final ResourceLocation STONE = new ResourceLocation("minecraft", "textures/block/polished_blackstone.png");
    private static final ResourceLocation CORE = new ResourceLocation("minecraft", "textures/block/sea_lantern.png");
    public SentinelRenderer(EntityRendererProvider.Context context) {
        super(context, new SentinelModel(SentinelModel.layer().bakeRoot()), .75F);
        addLayer(new RenderLayer<DungeonEnemy, SentinelModel>(this) {
            @Override
            public void render(PoseStack pose, MultiBufferSource buffers, int light, DungeonEnemy entity, float walk, float amount,
                               float partialTick, float age, float yaw, float pitch) {
                float red = .35F, green = .9F, blue = 1;
                if (entity.sentinelPhase() == 1) { red = .8F; green = .35F; }
                else if (entity.sentinelPhase() == 2) { red = 1; green = .7F; blue = .25F; }
                else if (entity.sentinelPhase() == 3) { red = 1; green = .25F; blue = .15F; }
                float pulse = entity.sentinelAttack() == 4 ? .45F : entity.sentinelAttack() >= 0 ? .8F + .2F * (float) Math.sin(age * .5F) : 1;
                getParentModel().renderCore(pose, buffers.getBuffer(RenderType.eyes(CORE)), LightTexture.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY, red * pulse, green * pulse, blue * pulse);
            }
        });
    }
    @Override public ResourceLocation getTextureLocation(DungeonEnemy entity) { return STONE; }
}
