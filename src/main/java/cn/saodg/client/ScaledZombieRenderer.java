package cn.saodg.client;

import cn.saodg.client.combat.CounterStroke;
import cn.saodg.client.combat.FxSettings;
import cn.saodg.client.combat.LungeDash;
import cn.saodg.client.combat.SweepBlade;
import cn.saodg.client.combat.SwordContact;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.SwordItem;
import net.minecraftforge.fml.ModList;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** The vanilla zombie body, proportional to taller dungeon enemies and posed by their attacks. */
final class ScaledZombieRenderer extends AbstractZombieRenderer<Zombie, ScaledZombieRenderer.Model> {
    private final float modelScale;

    // In vanilla the damage packet can precede the local sword by two ticks.
    // Latch once per confirmed hit so a camera change cannot replay the reaction.
    private record Contact(int received, float delay, float side, boolean counter) {
        float age(Zombie target, float partialTick) { return target.tickCount - received + partialTick - delay; }
    }
    private final Map<UUID, Contact> contacts = new WeakHashMap<>();

    private Contact contact(Zombie target) {
        if (!(target instanceof DungeonEnemy enemy) || target.deathTime > 0 || !target.isAlive() || target.isInvisible() || target.hurtTime <= 0) { return null; }
        int elapsed = target.hurtDuration - target.hurtTime;
        int received = target.tickCount - elapsed;
        Contact hit = contacts.get(target.getUUID());
        if (hit != null && hit.received() == received) { return hit; }
        if (elapsed > 1 || ModList.get().isLoaded("bettercombat")) { return null; }
        var client = Minecraft.getInstance();
        var player = client.player;
        var source = target.getLastDamageSource();
        if (player == null || source == null || !source.is(DamageTypes.PLAYER_ATTACK) || source.getDirectEntity() != player || source.getEntity() != player
                || !player.swinging || player.swingingArm != InteractionHand.MAIN_HAND || player.isUsingItem()
                || player.getMainHandItem().getItem().getClass() != SwordItem.class || player.distanceToSqr(target) > 16) { return null; }
        float crossing = CounterStroke.confirm(player, enemy.sentinelPhase() > 0);
        float delay = Mth.clamp(crossing - player.swingTime + elapsed, 0, 2);
        float side = player.getMainArm() == HumanoidArm.LEFT ? -1 : 1;
        hit = new Contact(received, delay, side, AttackPoses.counter(enemy, delay - elapsed, side));
        if (hit.counter()) {
            cn.saodg.client.combat.CounterReach.open(player, enemy, received, delay);
        }
        contacts.put(target.getUUID(), hit);
        return hit;
    }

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
    /** Planting a cut pivots the upper body at the hips. The other poses lean from the feet. */
    @Override
    protected void setupRotations(Zombie entity, PoseStack pose, float age, float yaw, float partialTick) {
        super.setupRotations(entity, pose, age, yaw, partialTick);
        if (!(entity instanceof DungeonEnemy enemy) || entity.deathTime > 0) { return; }
        Contact hit = contact(enemy);
        if (hit != null && !hit.counter()) {
            float since = hit.age(enemy, partialTick);
            if (since > 0 && since < 5) {
                // Take the cut at the hips, then let the shoulder settle over the stance.
                float t = since < 1 ? since : (5 - since) / 4;
                float kick = t * t * (3 - 2 * t);
                float hips = modelScale * .76F;
                pose.translate(0, hips, 0);
                pose.mulPose(Axis.XP.rotation(.145F * kick));
                pose.mulPose(Axis.ZP.rotation(.097F * hit.side() * kick));
                pose.translate(0, -hips, 0);
            }
        }
        var attack = AttackPoses.of(enemy, partialTick);
        var stance = attack.stance();
        float unit = modelScale / 16;
        float pivot = 12 * stance.weight() * unit;
        if (pivot > 0) { pose.translate(-stance.across() * unit, pivot - stance.drop() * unit, -stance.forward() * unit); }
        if (attack.lean() != 0) { pose.mulPose(Axis.XP.rotation(-attack.lean())); }
        if (pivot > 0) { pose.translate(0, -pivot, 0); }
    }

    /** A lunge leaves one afterimage behind: the same body in the pose it has now, warm, thin and soon gone. */
    @Override
    public void render(Zombie entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        Contact hit = contact(entity);
        float since = hit == null ? 0 : hit.age(entity, partialTick);
        if (hit != null && entity instanceof DungeonEnemy enemy) {
            SwordContact.show(enemy, since, partialTick, hit.side());
        }
        model.muteHurt = hit != null && (since < 0 || since >= 2.5F || FxSettings.flash() < 1);
        // Preserve night shading while keeping a close dungeon opponent readable between strikes.
        var viewer = Minecraft.getInstance().player;
        if (viewer != null && entity instanceof DungeonEnemy enemy && entity.isAlive() && !entity.isInvisible()) {
            float near = Mth.clamp((12 - viewer.distanceTo(enemy)) / 5, 0, 1);
            float strike = hit == null || since < 0 ? 0 : 1 - Mth.clamp(since / 5, 0, 1);
            int bounce = Math.round((7 + 4 * strike * FxSettings.flash()) * near);
            light = LightTexture.pack(Math.max(LightTexture.block(light), bounce), LightTexture.sky(light));
        }
        try { super.render(entity, yaw, partialTick, pose, buffers, light); }
        finally { model.muteHurt = false; }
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
        private boolean muteHurt;
        Model(ModelPart root) { super(root); }
        @Override public void renderToBuffer(PoseStack pose, VertexConsumer buffer, int light, int overlay, float red, float green, float blue, float alpha) {
            if (muteHurt && overlay == OverlayTexture.pack(0, true)) { overlay = OverlayTexture.NO_OVERLAY; }
            super.renderToBuffer(pose, buffer, light, overlay, red, green, blue, alpha);
        }
        @Override public void setupAnim(Zombie entity, float walk, float walked, float age, float headYaw, float headPitch) {
            // Shared model. Vanilla resets the walk angles but keeps per-part scale.
            rightLeg.yScale = leftLeg.yScale = 1;
            rightLeg.zRot = leftLeg.zRot = body.zRot = 0;
            rightArm.y = rightArm.getInitialPose().y;
            leftArm.y = leftArm.getInitialPose().y;
            super.setupAnim(entity, walk, walked, age, headYaw, headPitch);
            if (!(entity instanceof DungeonEnemy enemy) || entity.deathTime > 0) { return; }
            var pose = AttackPoses.of(enemy, Mth.clamp(age - entity.tickCount, 0, 1)); float part = pose.amount(); if (part <= 0) { return; }
            // Shoulders travel around the turned chest, as they do in the vanilla swing.
            body.yRot += pose.twist() * part; float sin = Mth.sin(pose.twist() * part), cos = Mth.cos(pose.twist() * part);
            rightArm.z = sin * 5; rightArm.x = -cos * 5; leftArm.z = -sin * 5; leftArm.x = cos * 5;
            float bank = pose.bank() * part;
            body.zRot -= bank;
            rightArm.y -= rightArm.x * Mth.sin(bank);
            leftArm.y -= leftArm.x * Mth.sin(bank);
            head.xRot += (pose.nod() - pose.lean() * .6F) * part;
            rightArm.xRot = Mth.lerp(part, rightArm.xRot, pose.rightX()); rightArm.yRot = Mth.lerp(part, rightArm.yRot, pose.rightY() + pose.twist() * .5F); rightArm.zRot = Mth.lerp(part, rightArm.zRot, pose.rightZ());
            leftArm.xRot = Mth.lerp(part, leftArm.xRot, pose.leftX()); leftArm.yRot = Mth.lerp(part, leftArm.yRot, pose.leftY() + pose.twist() * .5F); leftArm.zRot = Mth.lerp(part, leftArm.zRot, pose.leftZ());
            // Counter the lean at the hips so the feet stay under the body.
            float still = 1 - Math.min(1, walked); rightLeg.xRot += (pose.stride() + pose.lean() * .35F) * part * still; leftLeg.xRot += (pose.lean() * .35F - pose.stride()) * part * still;
            rightLeg.xRot += AttackPoses.scrape(enemy, Mth.clamp(age - entity.tickCount, 0, 1));
            float plant = pose.stance().weight() * still;
            if (plant > 0) {
                plant(rightLeg, pose.stance().leg(true, pose.lean()), plant);
                plant(leftLeg, pose.stance().leg(false, pose.lean()), plant);
            }
            // The hurt packet also boosts the vanilla walk speed. Only correct a grounded, confirmed counter.
            float support = AttackPoses.counterSupport(enemy, Mth.clamp(age - entity.tickCount, 0, 1));
            if (support > 0) {
                steady(rightLeg, CounterFooting.leg(pose, true), support);
                steady(leftLeg, CounterFooting.leg(pose, false), support);
            }
            hat.copyFrom(head);
        }

        private static void steady(ModelPart leg, AttackPose.Leg target, float weight) {
            leg.xRot = Mth.lerp(weight, leg.xRot, target.pitch());
            leg.zRot = Mth.lerp(weight, leg.zRot, target.roll());
            leg.yScale = Mth.lerp(weight, leg.yScale, target.length());
        }

        private static void plant(ModelPart leg, AttackPose.Leg target, float weight) {
            leg.xRot = Mth.lerp(weight, leg.xRot, target.pitch());
            leg.zRot = Mth.lerp(weight, leg.zRot, target.roll());
            leg.yScale = Mth.lerp(weight, 1, target.length());
        }
    }
}
