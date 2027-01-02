package cn.saodg.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Zombie;
import org.jetbrains.annotations.Nullable;

/** Renders scaled humanoid dungeon enemies with an optional bespoke SAO armor texture. */
final class ScaledZombieRenderer extends ZombieRenderer {
    private final float modelScale;
    @Nullable
    private final ResourceLocation texture;

    ScaledZombieRenderer(EntityRendererProvider.Context context, float modelScale, float shadowRadius) {
        this(context, modelScale, shadowRadius, null);
    }

    ScaledZombieRenderer(EntityRendererProvider.Context context, float modelScale, float shadowRadius,
                         @Nullable ResourceLocation texture) {
        super(context);
        this.modelScale = modelScale;
        this.shadowRadius = shadowRadius;
        this.texture = texture;
    }

    @Override
    protected void scale(Zombie entity, PoseStack pose, float partialTick) {
        pose.scale(modelScale, modelScale, modelScale);
    }

    @Override
    public ResourceLocation getTextureLocation(Zombie entity) {
        return texture != null ? texture : super.getTextureLocation(entity);
    }
}
