package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonMarker;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Original geometry: rune core, coffer, switch, open book and reset frame. No vanilla equipment renderer. */
public final class DungeonMarkerRenderer extends EntityRenderer<DungeonMarker> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(new ResourceLocation("saodg", "dungeon_marker"), "main");
    private static final ResourceLocation TEXTURE = new ResourceLocation("saodg", "textures/entity/dungeon_marker.png");
    private static final String[] PARTS = {"rune", "chest", "switch", "book", "reset", "opened", "clue"};
    private static final int[] COLORS = {0xFFD779, 0xF6BB55, 0x62E4EF, 0xBAA0FF, 0xFF927F, 0x8CADA1, 0x9FD8FF};
    private final ModelPart model;

    public DungeonMarkerRenderer(EntityRendererProvider.Context context) { super(context); model = context.bakeLayer(LAYER); }
    public static LayerDefinition layer() {
        var mesh = new MeshDefinition(); var root = mesh.getRoot();
        root.addOrReplaceChild("rune", CubeListBuilder.create().addBox(-3, -3, -3, 6, 6, 6)
                .addBox(-5, -1, -1, 2, 2, 2).addBox(3, -1, -1, 2, 2, 2)
                .addBox(-1, -5, -1, 2, 2, 2).addBox(-1, 3, -1, 2, 2, 2), PartPose.ZERO);
        root.addOrReplaceChild("chest", CubeListBuilder.create().addBox(-5, -3, -3, 10, 6, 6)
                .addBox(-5.5F, -4, -3.5F, 11, 2, 7).addBox(-1, -2, -4, 2, 3, 1), PartPose.ZERO);
        root.addOrReplaceChild("switch", CubeListBuilder.create().addBox(-4, -4, -1, 8, 8, 2)
                .addBox(-1, -1, -3, 2, 2, 6).addBox(-2, -6, -1, 4, 2, 2), PartPose.ZERO);
        var book = root.addOrReplaceChild("book", CubeListBuilder.create().addBox(-.5F, -3, -2, 1, 6, 4), PartPose.ZERO);
        book.addOrReplaceChild("left", CubeListBuilder.create().addBox(-5, -3, -.5F, 5, 6, 1), PartPose.rotation(0, -.45F, 0));
        book.addOrReplaceChild("right", CubeListBuilder.create().addBox(0, -3, -.5F, 5, 6, 1), PartPose.rotation(0, .45F, 0));
        root.addOrReplaceChild("reset", CubeListBuilder.create().addBox(-5, -5, -1, 10, 2, 2)
                .addBox(-5, 3, -1, 10, 2, 2).addBox(-5, -3, -1, 2, 6, 2)
                .addBox(3, -3, -1, 2, 4, 2).addBox(1, -1, -1.5F, 5, 2, 3), PartPose.ZERO);
        var opened = root.addOrReplaceChild("opened", CubeListBuilder.create().addBox(-5, -1, -3, 10, 4, 6), PartPose.ZERO);
        opened.addOrReplaceChild("lid", CubeListBuilder.create().addBox(-5.5F, -1, 0, 11, 2, 7), PartPose.offsetAndRotation(0, -2, -3.5F, -1.1F, 0, 0));
        root.addOrReplaceChild("clue", CubeListBuilder.create().addBox(-2, -2, -2, 4, 4, 4)
                .addBox(-4, 0, 0, 2, 2, 2).addBox(2, 0, 0, 2, 2, 2)
                .addBox(0, 2, 0, 2, 2, 2).addBox(0, -4, 0, 2, 2, 2), PartPose.ZERO);
        return LayerDefinition.create(mesh, 32, 32);
    }
    @Override public void render(DungeonMarker entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        int variant = Math.max(0, Math.min(6, entity.variant())); float age = entity.tickCount + partial;
        for (int i = 0; i < PARTS.length; i++) { model.getChild(PARTS[i]).visible = i == variant; }
        pose.pushPose(); pose.translate(0, .45 + Math.sin(age * .08) * .08, 0);
        pose.mulPose(Axis.YP.rotationDegrees(age * (variant == 0 ? 2 : variant == 6 ? 1.4F : .7F)));
        if (variant == 0) { pose.mulPose(Axis.ZP.rotationDegrees(45)); }
        int color = COLORS[variant];
        model.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                ((color >> 16) & 255) / 255F, ((color >> 8) & 255) / 255F, (color & 255) / 255F, 1);
        pose.popPose(); super.render(entity, yaw, partial, pose, buffers, light);
    }
    @Override public ResourceLocation getTextureLocation(DungeonMarker entity) { return TEXTURE; }
}
