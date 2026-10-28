package cn.saodg.client;

import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;

/** Original cuboid sentinel; uses vanilla block materials rather than a borrowed mob skin. */
public final class SentinelModel extends HierarchicalModel<DungeonEnemy> {
    private final ModelPart root;
    private final ModelPart head;
    private final ModelPart leftArm;
    private final ModelPart rightArm;
    private final ModelPart leftLeg;
    private final ModelPart rightLeg;
    private final ModelPart core;
    private final ModelPart eyes;

    public SentinelModel(ModelPart root) {
        this.root = root; head = root.getChild("head"); leftArm = root.getChild("left_arm"); rightArm = root.getChild("right_arm");
        leftLeg = root.getChild("left_leg"); rightLeg = root.getChild("right_leg"); core = root.getChild("core"); eyes = head.getChild("eyes");
    }
    public static LayerDefinition layer() {
        MeshDefinition mesh = new MeshDefinition(); var root = mesh.getRoot();
        var head = root.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-5, -6, -5, 10, 6, 10), PartPose.offset(0, -7, 0));
        head.addOrReplaceChild("crest", CubeListBuilder.create().texOffs(0, 0).addBox(-6, -2, -1, 12, 3, 3), PartPose.offset(0, -5, 0));
        head.addOrReplaceChild("eyes", CubeListBuilder.create().texOffs(0, 0).addBox(-3.5F, -3.5F, -5.12F, 7, 1, .2F), PartPose.ZERO);
        root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 0).addBox(-7, 0, -4, 14, 18, 8), PartPose.offset(0, -7, 0));
        root.addOrReplaceChild("core", CubeListBuilder.create().texOffs(0, 0).addBox(-2, -2, -.3F, 4, 4, .6F), PartPose.offset(0, 0, -4.1F));
        root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(0, 0).addBox(-3, -1, -4, 6, 21, 8), PartPose.offset(10, -5, 0));
        root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(0, 0).addBox(-3, -1, -4, 6, 21, 8), PartPose.offset(-10, -5, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(0, 0).addBox(-3, 0, -3, 6, 13, 6), PartPose.offset(4, 11, 0));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(0, 0).addBox(-3, 0, -3, 6, 13, 6), PartPose.offset(-4, 11, 0));
        return LayerDefinition.create(mesh, 16, 16);
    }
    @Override public ModelPart root() { return root; }
    @Override
    public void setupAnim(DungeonEnemy entity, float walk, float amount, float age, float yaw, float pitch) {
        root.getAllParts().forEach(ModelPart::resetPose);
        head.yRot = (float) Math.toRadians(yaw); head.xRot = (float) Math.toRadians(pitch) * .35F;
        float stride = (float) Math.cos(walk * .65F) * amount * .6F;
        leftLeg.xRot = stride; rightLeg.xRot = -stride; leftArm.xRot = -stride * .5F; rightArm.xRot = stride * .5F;
        switch (entity.sentinelAttack()) {
            case 0 -> { rightArm.xRot = -1.6F; rightArm.zRot = -.45F; }
            case 1 -> { leftArm.xRot = -2.5F; rightArm.xRot = -2.5F; }
            case 2 -> { leftArm.xRot = -1.2F; rightArm.xRot = -1.2F; }
            case 3 -> { head.xRot = -.15F; leftArm.xRot = -1.5F; rightArm.xRot = -1.5F; leftLeg.xRot = -.45F; rightLeg.xRot = .45F; }
            case 4 -> { head.xRot = .25F; leftArm.xRot = .3F; rightArm.xRot = .3F; leftArm.zRot = -.12F; rightArm.zRot = .12F; }
            default -> { if (entity.sentinelPhase() == 1) { leftArm.zRot = -.25F; rightArm.zRot = .25F; } }
        }
        core.zRot = (float) Math.PI / 4;
    }
    public void renderCore(PoseStack pose, VertexConsumer vertices, int light, int overlay, float red, float green, float blue) {
        core.render(pose, vertices, light, overlay, red, green, blue, 1);
        // Preserve the head's animated transform for the narrow eye slit.
        pose.pushPose(); head.translateAndRotate(pose); eyes.render(pose, vertices, light, overlay, red, green, blue, 1); pose.popPose();
    }
}
