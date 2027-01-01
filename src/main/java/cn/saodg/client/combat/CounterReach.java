package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;

/** Third-person sword motion. Only confirmed counters can mark or sound a contact. */
public final class CounterReach {
    private CounterReach() {}

    private static final class Cues {
        private static final SoundEvent CUT = cue("counter_cut");
        private static final SoundEvent DRIVE = cue("counter_drive");
    }
    private static final Vector3f WHITE = new Vector3f(.92F, .99F, 1);
    private static Swing preparation;
    private static Contact action;
    private static Edge edge;

    private static SoundEvent cue(String id) {
        return SoundEvent.createVariableRangeEvent(new ResourceLocation("saodg", "combat_" + id));
    }

    private static class Swing {
        final WeakReference<LocalPlayer> owner;
        final WeakReference<DungeonEnemy> enemy;
        final Item sword;
        final int slot, swing;
        final boolean drive;

        Swing(LocalPlayer player, DungeonEnemy target, int swing) {
            this.owner = new WeakReference<>(player);
            this.enemy = new WeakReference<>(target);
            this.sword = player.getMainHandItem().getItem();
            this.slot = player.getInventory().selected;
            this.swing = swing;
            this.drive = target.sentinelPhase() > 0;
        }

        boolean matches(LocalPlayer me, DungeonEnemy target) {
            return me != null && owner.get() == me && target != null && enemy.get() == target && target.level() == me.level()
                    && target.isAlive() && !target.isInvisible() && me.isAlive() && !me.isSpectator()
                    && !me.isUsingItem() && me.getInventory().selected == slot && me.getMainHandItem().is(sword)
                    && (!me.swinging || me.tickCount - me.swingTime == swing)
                    && me.distanceToSqr(target) <= 20;
        }
    }

    private static final class Contact extends Swing {
        final int received;
        final float delay;
        boolean sounded;

        Contact(LocalPlayer player, DungeonEnemy target, int received, float delay) {
            super(player, target, player.tickCount - player.swingTime);
            this.received = received;
            this.delay = delay;
        }
    }

    private static boolean supported(LocalPlayer player) {
        return !ModList.get().isLoaded("bettercombat") && player.getMainHandItem().getItem().getClass() == SwordItem.class;
    }

    /** Forge posts the attempt before swing() starts at -1. The next entity tick advances it to zero. */
    public static void prepare(LocalPlayer player, DungeonEnemy enemy) {
        var game = Minecraft.getInstance();
        if (game.player != player || game.getCameraEntity() != player || game.options.getCameraType().isFirstPerson()
                || player.swinging || player.isUsingItem() || player.distanceToSqr(enemy) > 16 || !supported(player)) { return; }
        preparation = new Swing(player, enemy, player.tickCount + 1);
    }

    /** A missed attack eases out short of contact instead of snapping back to the vanilla swing. */
    static float drawAge(float ticks) {
        if (ticks <= 1.25F) { return ticks - 2; }
        float brake = Mth.clamp((ticks - 1.25F) * 2, 0, 1);
        return -.75F + .25F * brake * (2 - brake) - 1.5F * ease((ticks - 1.75F) / 2.25F);
    }

    public static void open(LocalPlayer player, DungeonEnemy target, int received, float delay) {
        if (!supported(player)) { return; }
        if (action != null && action.owner.get() == player && action.swing == player.tickCount - player.swingTime) { return; }
        preparation = null;
        action = new Contact(player, target, received, delay);
    }

    /** Trigger once at the crossing. A late, hidden or cancelled pose never creates a second sound. */
    static void strike(LocalPlayer me, DungeonEnemy target, float age, Vec3 center) {
        Contact hit = action;
        if (hit == null || hit.sounded || age < 0 || age > 1.25F || !hit.matches(me, target)) { return; }
        hit.sounded = true;
        me.level().playLocalSound(center.x, center.y, center.z, hit.drive ? Cues.DRIVE : Cues.CUT,
                SoundSource.PLAYERS, hit.drive ? .93F : .87F, 1, false);
    }

    private static float ease(float t) {
        float u = Mth.clamp(t, 0, 1);
        return u * u * (3 - 2 * u);
    }

    private static Vector3f local(Matrix4f inverse, Vec3 origin, Vec3 point) {
        return inverse.transformPosition(point.subtract(origin).toVector3f());
    }

    private static Vec3 world(Matrix4f forward, Vec3 origin, Vector3f point) {
        return origin.add(new Vec3(forward.transformPosition(new Vector3f(point))));
    }

    /** The wrist rotates around the actual item grip, independently of the elbow. */
    public record Wrist(HumanoidArm arm, Vector3f grip, Quaternionf turn, Edge sample, Runnable reset) {
        public void restore() { reset.run(); }

        public void apply(HumanoidArm side, PoseStack stack) {
            if (side != arm) { return; }
            stack.translate(grip.x, grip.y, grip.z);
            stack.mulPose(turn);
            stack.translate(-grip.x, -grip.y, -grip.z);
            if (sample == null) { return; }
            edge = sample;
        }
    }

    public record Edge(Vec3 grip, Vec3 tip, Vec3 contact, float age, boolean drive, float side, int seed) {}

    /** Arm swing and wrist aim share the reaction clock already used by the enemy model. */
    public static Wrist reach(PlayerModel<?> model, LivingEntity entity, float ageInTicks, float walkAmount) {
        if (!(entity instanceof LocalPlayer me)) { return null; }
        boolean drawing = preparation != null && me.swinging && me.swingingArm == InteractionHand.MAIN_HAND
                && me.swingTime >= 0 && me.tickCount - me.swingTime == preparation.swing;
        Swing hit = drawing ? preparation : action;
        if (hit == null) { return null; }
        var game = Minecraft.getInstance();
        var target = hit.enemy.get();
        if (game.player != me || game.getCameraEntity() != me || game.options.getCameraType().isFirstPerson()
                || me.isInvisible() || me.isCrouching() || me.isSwimming() || me.isFallFlying() || me.isPassenger()
                || me.isSleeping() || me.isAutoSpinAttack() || me.isVisuallySwimming()
                || !hit.matches(me, target)) { return null; }
        float partial = Mth.clamp(ageInTicks - me.tickCount, 0, 1);
        float age = drawing ? drawAge(me.swingTime + partial) : target.tickCount - action.received + partial - action.delay;
        if (age <= -1.85F || age >= 5.6F) { return null; }
        var hand = me.getMainArm();
        boolean left = hand == HumanoidArm.LEFT;
        int sign = left ? -1 : 1;
        float load = ease((age + 1.85F) / 1.60F);
        float release = ease((age - (hit.drive ? 1.85F : 2.22F)) / (hit.drive ? 3.75F : 3.38F));
        float blend = load * (1 - release);
        float cut = Mth.clamp(age / (age < 0 ? 1.75F : 2.12F), -1, 1);
        if (cut > 0) { cut *= 1.5F - .5F * cut * cut; }
        float drive = ease((age + 1.75F) / 1.75F) * (1 - ease((age - 1.05F) / 2.5F));

        var item = me.getMainHandItem();
        var context = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        var held = game.getItemRenderer().getModel(item, me.level(), me, me.getId() + context.ordinal());
        if (held.isCustomRenderer()) { return null; }
        var origin = me.getPosition(partial);
        var center = target.getPosition(partial).add(0, target.getBbHeight() * .57, 0);
        var inward = origin.subtract(center).multiply(1, 0, 1).normalize();
        var across = new Vec3(-inward.z * sign, 0, inward.x * sign);
        var contact = center.add(inward.scale(target.getBbWidth() * .66));
        var aim = hit.drive
                ? contact.add(across.scale(-.36 * (1 - drive))).add(0, .24 * (1 - drive), 0)
                : contact.add(across.scale(1.40 * cut)).add(0, -.93 * cut, 0);
        var arm = left ? model.leftArm : model.rightArm;
        var sleeve = left ? model.leftSleeve : model.rightSleeve;
        var pose = new PoseStack();
        float yaw = Mth.rotLerp(partial, me.yBodyRotO, me.yBodyRot);
        pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
        pose.scale(-.9375F, -.9375F, .9375F);
        pose.translate(0, -1.501F, 0);
        var torso = new Matrix4f(pose.last().pose());
        var goal = local(new Matrix4f(torso).invert(), origin, aim);
        if (!goal.isFinite() || goal.z > -.28F) { return null; }

        // Leave the gait alone at a run. The planted pose never moves the entity or the camera.
        float footing = me.onGround() ? 1 - ease(walkAmount / .58F) : 0;
        var stance = CounterStance.sample(age, hit.drive, footing);
        var reset = CounterStance.save(model);
        stance.apply(model, sign, blend, footing);
        var direction = goal.sub(arm.x / 16F, arm.y / 16F, arm.z / 16F).normalize();
        if (!direction.isFinite() || direction.z > -.20F) {
            reset.run();
            return null;
        }

        // The shoulder leads, the wrist crosses, then the hand drops into recovery.
        float lift = -(float) Math.acos(Mth.clamp(direction.y, -1, 1));
        float turn = (float) Math.atan2(-direction.x, -direction.z);
        arm.xRot = Mth.lerp(blend, arm.xRot, lift + (hit.drive ? .10F * (1 - drive) : .11F * cut));
        arm.yRot = Mth.lerp(blend, arm.yRot, turn);
        arm.zRot = Mth.lerp(blend, arm.zRot, sign * (hit.drive ? -.08F : -.17F * cut));
        sleeve.copyFrom(arm);
        if ("slim".equals(me.getModelName())) { pose.translate(sign * .5F / 16, 0, 0); }
        arm.translateAndRotate(pose);
        var shoulder = new Matrix4f(pose.last().pose());

        // ItemInHandLayer applies these three transforms after translateToHand.
        var itemPose = new PoseStack();
        itemPose.mulPose(Axis.XP.rotationDegrees(-90));
        itemPose.mulPose(Axis.YP.rotationDegrees(180));
        itemPose.translate(sign / 16F, .125F, -.625F);
        held.applyTransform(context, itemPose, left);
        var grip = itemPose.last().pose().transformPosition(new Vector3f(-.3125F, -.3125F, 0));
        var tip = itemPose.last().pose().transformPosition(new Vector3f(.4375F, .4375F, 0));
        var blade = new Vector3f(tip).sub(grip);
        var look = local(new Matrix4f(shoulder).invert(), origin, aim).sub(grip);
        if (!look.isFinite() || !blade.isFinite() || blade.lengthSquared() < .01F || look.lengthSquared() < .12F) {
            reset.run();
            return null;
        }
        var targetRotation = new Quaternionf().rotationTo(new Vector3f(blade).normalize(), look.normalize());
        var bend = new Quaternionf().slerp(targetRotation, blend);
        var end = bend.transform(blade).add(grip);
        var sample = drawing ? null : new Edge(world(shoulder, origin, grip), world(shoulder, origin, end),
                contact, age, hit.drive, sign, target.getId());
        return new Wrist(hand, grip, bend, sample, reset);
    }

    static void beginFrame() { edge = null; }
    static boolean pending() { return edge != null; }

    static double extension(double projection, float strength) {
        return (.065 + Mth.clamp(projection, 0, .32)) * Math.sqrt(strength);
    }

    /** The visible edge starts on the displayed sword, with a short taper after the point. */
    static void paint(LightBrush brush, Vec3 camera) {
        var stroke = edge;
        edge = null;
        if (stroke == null || stroke.age < -1.08F || stroke.age > 1.72F) { return; }
        float strength = ease((stroke.age + 1.08F) / 1.08F) * (1 - ease((stroke.age - .08F) / 1.64F));
        float flash = .36F + .64F * FxSettings.flash();
        var blade = stroke.tip.subtract(stroke.grip).normalize();
        var toHit = stroke.contact.subtract(stroke.tip);
        double room = toHit.length();
        if (room > 2.1) { return; }
        // Project along the edge so a glint shortens when the blade sweeps across the target.
        double length = extension(toHit.dot(blade), strength);
        var tip = stroke.tip.subtract(camera);
        var start = tip.subtract(blade.scale(.46));
        var end = tip.add(blade.scale(length));
        float glow = strength * flash;
        var colors = CombatPalette.INTERRUPT;
        brush.with(LightBrush.STREAK, stroke.seed);
        brush.streak(start, end, .031, .076, colors.tint(), .30F * glow, .73F * glow, 0);
        brush.streak(tip.subtract(blade.scale(.23)), end, .016, .034, colors.hot(), .82F * glow, .67F * glow, 0);
        brush.spike(tip.subtract(blade.scale(.07)), end, .018 * glow, WHITE, .98F * glow);
        if (!stroke.drive && brush.room()) {
            var side = new Vec3(-blade.z * stroke.side, .62, blade.x * stroke.side).normalize();
            int count = FxSettings.pieces(2);
            for (int i = 1; i <= count; i++) {
                var wake = end.add(side.scale(i * .084 * strength)).subtract(blade.scale(.12 * i));
                brush.streak(tip, wake, .008, .022, colors.hot(), .30F * glow / i, .26F * glow / i, i);
            }
        }
    }
}
