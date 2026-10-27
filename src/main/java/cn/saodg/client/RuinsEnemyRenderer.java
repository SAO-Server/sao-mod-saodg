package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

public final class RuinsEnemyRenderer extends MobRenderer<DungeonEnemy, RuinsEnemyModel> {
    private static final ResourceLocation STONE = new ResourceLocation("minecraft", "textures/block/polished_blackstone.png");
    private static final ResourceLocation CORE = new ResourceLocation("minecraft", "textures/block/sea_lantern.png");
    private final ZombieRenderer legacy;
    public RuinsEnemyRenderer(EntityRendererProvider.Context context) {
        super(context, new RuinsEnemyModel(RuinsEnemyModel.layer().bakeRoot()), .5F); legacy = new ZombieRenderer(context);
        addLayer(new RenderLayer<DungeonEnemy, RuinsEnemyModel>(this) {
            @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, DungeonEnemy entity, float walk, float amount,
                                         float partialTick, float age, float yaw, float pitch) {
                float red = 1, green = .7F, blue = .3F;
                if (entity.combatRole() == 1) { red = .3F; green = 1; blue = .8F; }
                else if (entity.combatRole() == 2) { red = .8F; green = .4F; blue = 1; }
                if (entity.combatState() == 3) { red = .5F; green = .75F; blue = 1; }
                float pulse = entity.combatState() == 1 ? .75F + .25F * (float) Math.sin(age * .6F) : 1;
                getParentModel().renderCore(pose, buffers.getBuffer(RenderType.eyes(CORE)), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, red * pulse, green * pulse, blue * pulse);
            }
        });
    }
    @Override public void render(DungeonEnemy entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        if (entity.combatRole() < 0) { legacy.render(entity, yaw, partialTick, pose, buffers, light); }
        else { super.render(entity, yaw, partialTick, pose, buffers, light); }
    }
    @Override public ResourceLocation getTextureLocation(DungeonEnemy entity) { return STONE; }
}
