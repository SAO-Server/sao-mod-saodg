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

/** Original stone constructs. Weapons are model geometry, never inventory assets or extra loot. */
public final class RuinsEnemyModel extends HierarchicalModel<DungeonEnemy> {
    private final ModelPart root, head, leftArm, rightArm, leftLeg, rightLeg, core, eyes, mantle, blade, staff;
    public RuinsEnemyModel(ModelPart root) {
        this.root = root; head = root.getChild("head"); leftArm = root.getChild("left_arm"); rightArm = root.getChild("right_arm");
        leftLeg = root.getChild("left_leg"); rightLeg = root.getChild("right_leg"); core = root.getChild("core"); eyes = head.getChild("eyes");
        mantle = root.getChild("mantle"); blade = rightArm.getChild("blade"); staff = rightArm.getChild("staff");
    }
    public static LayerDefinition layer() {
        var mesh = new MeshDefinition(); var root = mesh.getRoot();
        var head = root.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4, -8, -4, 8, 8, 8), PartPose.ZERO);
        head.addOrReplaceChild("eyes", CubeListBuilder.create().texOffs(0, 0).addBox(-3, -5, -4.12F, 6, 1, .2F), PartPose.ZERO);
        root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 0).addBox(-4, 0, -2.5F, 8, 12, 5), PartPose.ZERO);
        root.addOrReplaceChild("core", CubeListBuilder.create().texOffs(0, 0).addBox(-1.5F, -1.5F, -.2F, 3, 3, .4F), PartPose.offset(0, 5, -2.65F));
        root.addOrReplaceChild("mantle", CubeListBuilder.create().texOffs(0, 0).addBox(-8, -1, -4, 16, 4, 8), PartPose.offset(0, 0, 0));
        root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(0, 0).addBox(-2, -2, -2, 4, 12, 4), PartPose.offset(6, 2, 0));
        var right = root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(0, 0).addBox(-2, -2, -2, 4, 12, 4), PartPose.offset(-6, 2, 0));
        right.addOrReplaceChild("blade", CubeListBuilder.create().texOffs(0, 0).addBox(-.8F, 6, -12, 1.6F, 2, 15), PartPose.ZERO);
        right.addOrReplaceChild("staff", CubeListBuilder.create().texOffs(0, 0).addBox(-1, -12, -3, 2, 30, 2)
                .addBox(-2.5F, -16, -4.5F, 5, 5, 5), PartPose.ZERO);
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(0, 0).addBox(-2, 0, -2, 4, 12, 4), PartPose.offset(2, 12, 0));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(0, 0).addBox(-2, 0, -2, 4, 12, 4), PartPose.offset(-2, 12, 0));
        return LayerDefinition.create(mesh, 16, 16);
    }
    @Override public ModelPart root() { return root; }
    @Override public void setupAnim(DungeonEnemy entity, float walk, float amount, float age, float yaw, float pitch) {
        root.getAllParts().forEach(ModelPart::resetPose); int role = entity.combatRole();
        mantle.visible = role == 0; blade.visible = role == 1; staff.visible = role == 2;
        head.yRot = (float) Math.toRadians(yaw); head.xRot = (float) Math.toRadians(pitch) * .4F;
        float stride = (float) Math.cos(walk * .65F) * amount * .65F;
        leftLeg.xRot = stride; rightLeg.xRot = -stride; leftArm.xRot = -stride * .5F; rightArm.xRot = stride * .5F;
        if (entity.combatState() == 1) {
            if (role == 0) { rightArm.xRot = -1.5F; rightArm.zRot = -.5F; }
            else if (role == 1) { rightArm.xRot = -.7F; rightArm.yRot = -.35F; }
            else { rightArm.xRot = -.5F; leftArm.xRot = -1.8F; }
        } else if (entity.combatState() == 3) { head.xRot = .5F; leftArm.zRot = -.25F; rightArm.zRot = .25F; }
        core.zRot = (float) Math.PI / 4;
    }
    public void renderCore(PoseStack pose, VertexConsumer vertices, int light, int overlay, float red, float green, float blue) {
        core.render(pose, vertices, light, overlay, red, green, blue, 1);
        pose.pushPose(); head.translateAndRotate(pose); eyes.render(pose, vertices, light, overlay, red, green, blue, 1); pose.popPose();
    }
}
