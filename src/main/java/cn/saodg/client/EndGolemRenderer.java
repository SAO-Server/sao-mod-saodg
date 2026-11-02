package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/** Reuses our own sentinel mesh with a six-block body and an End-stone surface. */
public final class EndGolemRenderer extends SentinelRenderer {
    private static final ResourceLocation STONE = new ResourceLocation("minecraft", "textures/block/end_stone.png");
    public EndGolemRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 1.2F; }
    @Override protected void scale(DungeonEnemy entity, PoseStack pose, float partialTick) { pose.scale(2.5F, 2.5F, 2.5F); }
    @Override public ResourceLocation getTextureLocation(DungeonEnemy entity) { return STONE; }
}
