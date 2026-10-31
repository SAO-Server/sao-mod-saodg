package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.block.RewardChestBlock;
import cn.saodg.platform.forge.entity.DungeonRewardChest;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

public final class DungeonRewardChestRenderer extends EntityRenderer<DungeonRewardChest> {
    private final net.minecraft.client.renderer.block.BlockRenderDispatcher blocks;
    public DungeonRewardChestRenderer(EntityRendererProvider.Context context) { super(context); blocks = context.getBlockRenderDispatcher(); shadowRadius = 1.2F; }
    @Override public void render(DungeonRewardChest chest, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        RewardChestEffects.track(chest);
        pose.pushPose(); pose.mulPose(Axis.YP.rotationDegrees(180 - chest.getYRot()));
        pose.scale(DungeonRewardChest.MODEL_SCALE, DungeonRewardChest.MODEL_SCALE, DungeonRewardChest.MODEL_SCALE);
        pose.translate(-.5, 0, -.5);
        var state = SaodgRegistries.REWARD_CHEST.get().defaultBlockState().setValue(RewardChestBlock.TIER, chest.tier()).setValue(RewardChestBlock.OPEN, chest.open());
        blocks.renderSingleBlock(state, pose, buffers, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        pose.popPose(); super.render(chest, yaw, partial, pose, buffers, light);
    }
    @Override public ResourceLocation getTextureLocation(DungeonRewardChest chest) { return TextureAtlas.LOCATION_BLOCKS; }
}
