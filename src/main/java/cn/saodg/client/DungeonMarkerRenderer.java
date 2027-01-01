package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonMarker;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class DungeonMarkerRenderer extends EntityRenderer<DungeonMarker> {
    // The order matches DungeonMarker.appearance.
    private static final ItemStack[] ICONS = {
            new ItemStack(Items.AMETHYST_SHARD),
            new ItemStack(Items.CHEST),
            new ItemStack(Items.LEVER),
            new ItemStack(Items.BOOK),
            new ItemStack(Items.REDSTONE_TORCH),
            new ItemStack(Items.HOPPER),
            new ItemStack(Items.PAPER)
    };
    private final ItemRenderer items;

    public DungeonMarkerRenderer(EntityRendererProvider.Context context) {
        super(context);
        items = context.getItemRenderer();
    }

    @Override
    public void render(DungeonMarker entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        int variant = Mth.clamp(entity.variant(), 0, ICONS.length - 1);
        // Offset per marker: several in one room should not bob in lockstep.
        float age = entity.tickCount + partial + (entity.getId() * 37 & 255);
        pose.pushPose();
        pose.translate(0, .45 + Math.sin(age * .08) * .08, 0);
        pose.mulPose(Axis.YP.rotationDegrees(age * (variant == 0 ? 2 : variant == 6 ? 1.4F : .7F)));
        items.renderStatic(ICONS[variant], ItemDisplayContext.GROUND, LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId());
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(DungeonMarker entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
