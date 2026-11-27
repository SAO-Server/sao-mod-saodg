package cn.saodg.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.world.entity.monster.Zombie;

/** Keeps the vanilla fallback proportional to taller dungeon enemies. */
final class ScaledZombieRenderer extends ZombieRenderer {
    private final float modelScale;

    ScaledZombieRenderer(EntityRendererProvider.Context context, float modelScale, float shadowRadius) {
        super(context);
        this.modelScale = modelScale;
        this.shadowRadius = shadowRadius;
    }

    @Override
    protected void scale(Zombie entity, PoseStack pose, float partialTick) {
        pose.scale(modelScale, modelScale, modelScale);
    }
}
