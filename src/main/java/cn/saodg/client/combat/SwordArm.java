package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.EnumSet;

/** First person only. Keep the last three rows of the player's arm skin on the grip. */
final class SwordArm {
    private SwordArm() {}
    private static final float SIZE = .49F;
    private static final ModelPart NORMAL = model(4);
    private static final ModelPart SLIM = model(3);

    private static ModelPart model(int width) {
        var mesh = new MeshDefinition();
        var sides = EnumSet.of(Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH);
        for (boolean left : new boolean[]{false, true}) {
            String side = left ? "left" : "right";
            int u = left ? 32 : 40, v = left ? 48 : 16;
            float edge = -.5f * width;
            mesh.getRoot().addOrReplaceChild(side + "Fist", CubeListBuilder.create()
                    .texOffs(u, v + 9).addBox(edge, -1.5f, -2, width, 3, 4, sides)
                    .texOffs(u, v).addBox(edge, -1.5f, -2, width, 3, 4, EnumSet.of(Direction.UP)), PartPose.ZERO);
            mesh.getRoot().addOrReplaceChild(side + "Arm", CubeListBuilder.create()
                    .texOffs(u, v + 2).addBox(edge, 0, -2, width, 7, 4), PartPose.ZERO);
            mesh.getRoot().addOrReplaceChild(side + "Sleeve", CubeListBuilder.create()
                    .texOffs(left ? 48 : 40, left ? 50 : 34)
                    .addBox(edge, 0, -2, width, 7, 4, new CubeDeformation(.23f, 0, .23f)), PartPose.ZERO);
        }
        return LayerDefinition.create(mesh, 64, 64).bakeRoot();
    }

    // The grip of the vanilla 16×16 sword is the strip between pixels (2,13)
    // and (4,11). Position from its lower half so the fist comes up from
    // below the frame with the handle, then slips back out with it.
    static void draw(LocalPlayer player, boolean left, PoseStack pose, CounterStroke.Pose hand,
                     BakedModel model, ItemDisplayContext context, MultiBufferSource buffers, int light) {
        if (player.isInvisible()) { return; }
        int side = left ? -1 : 1;
        var held = new PoseStack();
        hand.apply(held, side);
        model.applyTransform(context, held, left);
        var matrix = held.last().pose();
        var grip = matrix.transformPosition(new Vector3f(-.3125F, -.3125F, 0));
        var edge = matrix.transformDirection(new Vector3f(1, 1, 0)).normalize();
        if (!edge.isFinite() || !grip.isFinite() || grip.z > -.19F) { return; }

        // Keep the elbow outside the frame. Roll the wrist with the edge
        // projected into the forearm plane, without flipping at the poles.
        var elbow = new Vector3f(.355F * side + .15F * grip.x, -.489F + .18F * grip.y, -.17F);
        var forward = new Vector3f(grip).sub(elbow);
        float length = forward.length();
        if (length <= .07F) { return; }
        forward.div(length);
        var rest = new Quaternionf().rotationTo(0, 0, -1, forward.x, forward.y, forward.z);
        rest.transformInverse(edge);
        float roll = -.48f * edge.x * edge.y;
        var turn = rest.rotateZ(roll).rotateX(-(float) Math.PI * .5f);
        var parts = "slim".equals(player.getModelName()) ? SLIM : NORMAL;
        String arm = left ? "left" : "right";
        var buffer = buffers.getBuffer(RenderType.entityTranslucent(player.getSkinTextureLocation()));
        pose.pushPose();
        try {
            pose.translate(grip.x, grip.y, grip.z);
            pose.mulPose(turn);
            pose.scale(SIZE, SIZE, SIZE);
            parts.getChild(arm + "Fist").render(pose, buffer, light, OverlayTexture.NO_OVERLAY);
            float span = length / SIZE;
            pose.translate(0, -span, 0);
            pose.scale(1, (16 * span - 1.5f) / 7, 1);
            parts.getChild(arm + "Arm").render(pose, buffer, light, OverlayTexture.NO_OVERLAY);
            if (player.isModelPartShown(left ? PlayerModelPart.LEFT_SLEEVE : PlayerModelPart.RIGHT_SLEEVE)) {
                parts.getChild(arm + "Sleeve").render(pose, buffer, light, OverlayTexture.NO_OVERLAY);
            }
        } finally {
            pose.popPose();
        }
    }
}
