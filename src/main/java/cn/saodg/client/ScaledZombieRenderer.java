package cn.saodg.client;

import cn.saodg.client.combat.LungeDash;
import cn.saodg.client.combat.SweepBlade;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.ZombieModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.AbstractZombieRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.monster.Zombie;

/** The vanilla zombie body, proportional to taller dungeon enemies and posed by their attacks. */
final class ScaledZombieRenderer extends AbstractZombieRenderer<Zombie, ScaledZombieRenderer.Model> {
    private final float modelScale;

    ScaledZombieRenderer(EntityRendererProvider.Context context, float modelScale, float shadowRadius) {
        super(context, new Model(context.bakeLayer(ModelLayers.ZOMBIE)), new Model(context.bakeLayer(ModelLayers.ZOMBIE_INNER_ARMOR)), new Model(context.bakeLayer(ModelLayers.ZOMBIE_OUTER_ARMOR)));
        this.modelScale = modelScale;
        this.shadowRadius = shadowRadius;
    }

    @Override
    protected void scale(Zombie entity, PoseStack pose, float partialTick) {
        float press = entity instanceof DungeonEnemy enemy && entity.deathTime == 0 ? AttackPoses.press(enemy, partialTick) : 0;
        pose.scale(modelScale * (1 + press * .45F), modelScale * (1 - press), modelScale * (1 + press * .45F));
    }
    /** Leans the whole body from the feet; the model's own joints cannot do that without tearing at the hips. */
    @Override
    protected void setupRotations(Zombie entity, PoseStack pose, float age, float yaw, float partialTick) {
        super.setupRotations(entity, pose, age, yaw, partialTick);
        float lean = entity instanceof DungeonEnemy enemy && entity.deathTime == 0 ? AttackPoses.of(enemy, partialTick).lean() : 0;
        if (lean != 0) { pose.mulPose(Axis.XP.rotation(-lean)); }
    }

    /** A lunge leaves one afterimage behind: the same body in the pose it has now, warm, thin and soon gone. */
    @Override
    public void render(Zombie entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(entity, yaw, partialTick, pose, buffers, light);
        // Capture the animated wrist before the shared model is reused for the next enemy.
        if (entity.isAlive() && !entity.isInvisible() && entity.getMainHandItem().isEmpty()) {
            SweepBlade.capture(entity, () -> {
                var transform = new PoseStack();
                setupRotations(entity, transform, entity.tickCount + partialTick, Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot), partialTick);
                transform.scale(-1, -1, 1);
                scale(entity, transform, partialTick);
                transform.translate(0, -1.501F, 0);
                model.rightArm.translateAndRotate(transform);
                var hand = transform.last().pose().transformPosition(-1 / 16F, 8.5F / 16F, 0, new org.joml.Vector3f());
                return entity.getPosition(partialTick).add(hand.x, hand.y, hand.z);
            });
        }
        var ghost = LungeDash.ghost(entity, partialTick); if (ghost == null || entity.isInvisible()) { return; }
        pose.pushPose(); pose.translate(ghost.offset().x, ghost.offset().y, ghost.offset().z);
        setupRotations(entity, pose, entity.tickCount + partialTick, Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot), partialTick);
        pose.scale(-1, -1, 1); scale(entity, pose, partialTick); pose.translate(0, -1.501F, 0);
        model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityTranslucentEmissive(getTextureLocation(entity))), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1, .84F, .56F, ghost.alpha());
        pose.popPose();
    }

    static final class Model extends ZombieModel<Zombie> {
        Model(ModelPart root) { super(root); }
        @Override public void setupAnim(Zombie entity, float walk, float walked, float age, float headYaw, float headPitch) {
            super.setupAnim(entity, walk, walked, age, headYaw, headPitch);
            if (!(entity instanceof DungeonEnemy enemy) || entity.deathTime > 0) { return; }
            var pose = AttackPoses.of(enemy, Mth.clamp(age - entity.tickCount, 0, 1)); float part = pose.amount(); if (part <= 0) { return; }
            // Shoulders travel around the turned chest, as they do in the vanilla swing.
            body.yRot += pose.twist() * part; float sin = Mth.sin(pose.twist() * part), cos = Mth.cos(pose.twist() * part);
            rightArm.z = sin * 5; rightArm.x = -cos * 5; leftArm.z = -sin * 5; leftArm.x = cos * 5;
            head.xRot += (pose.nod() - pose.lean() * .6F) * part;
            rightArm.xRot = Mth.lerp(part, rightArm.xRot, pose.rightX()); rightArm.yRot = Mth.lerp(part, rightArm.yRot, pose.rightY() + pose.twist() * .5F); rightArm.zRot = Mth.lerp(part, rightArm.zRot, pose.rightZ());
            leftArm.xRot = Mth.lerp(part, leftArm.xRot, pose.leftX()); leftArm.yRot = Mth.lerp(part, leftArm.yRot, pose.leftY() + pose.twist() * .5F); leftArm.zRot = Mth.lerp(part, leftArm.zRot, pose.leftZ());
            // Counter the lean at the hips so the feet stay under the body.
            float still = 1 - Math.min(1, walked); rightLeg.xRot += (pose.stride() + pose.lean() * .35F) * part * still; leftLeg.xRot += (pose.lean() * .35F - pose.stride()) * part * still;
            rightLeg.xRot += AttackPoses.scrape(enemy, Mth.clamp(age - entity.tickCount, 0, 1));
            hat.copyFrom(head);
        }
    }
}
