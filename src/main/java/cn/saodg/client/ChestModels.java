package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.block.RewardChestBlock;
import cn.saodg.platform.forge.block.RewardChestTier;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraftforge.client.model.data.ModelData;

/**
 * Angry's reward chest block models (closed / _open, per tier) drawn in the GUI the way an item renders a block model:
 * the vanilla block display (30° down, 225° round, 0.625), plus an extra turn {@code yaw} for the cards' slow sway.
 */
final class ChestModels {
    private ChestModels() {}
    /** {@code size}: GUI units a 16-px item would span at this scale (16 = item size). */
    static void draw(GuiGraphics graphics, String tier, boolean open, float cx, float cy, float size, float yaw) {
        var minecraft = Minecraft.getInstance(); if (size <= 0) { return; }
        var state = SaodgRegistries.REWARD_CHEST.get().defaultBlockState()
                .setValue(RewardChestBlock.OPEN, open).setValue(RewardChestBlock.TIER, RewardChestTier.forChoice(tier));
        var pose = graphics.pose(); pose.pushPose();
        pose.translate(cx, cy, 150);
        pose.scale(size, -size, size);
        pose.mulPose(Axis.XP.rotationDegrees(30)); pose.mulPose(Axis.YP.rotationDegrees(225 + yaw));
        pose.scale(.625F, .625F, .625F);
        pose.translate(-.5F, -.5F, -.5F);
        var buffers = graphics.bufferSource();
        minecraft.getBlockRenderer().renderSingleBlock(state, pose, buffers, 0xF000F0, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        graphics.flush();
        pose.popPose();
    }
    /** The cards' slow sway, in degrees; each tier on its own phase. */
    static float sway(String tier, long now) { return (float) Math.sin(now / 1700.0 + tier.length()) * 9; }
}
