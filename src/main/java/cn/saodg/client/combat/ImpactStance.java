package cn.saodg.client.combat;

import cn.saodg.platform.forge.entity.DungeonEnemy;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;

/** The local swordsman's response to a direct hit. Only the drawn model moves around the player's hips. */
public final class ImpactStance {
    private ImpactStance() {}

    private record Hit(WeakReference<LocalPlayer> owner, WeakReference<DamageSource> source, int start,
                       int slot, Item sword, boolean cleave, float stride, float approach, Motion motion) {}
    private static Hit hit;
    private static WeakReference<LocalPlayer> lastGrounded;
    private static int groundTick;
    private static float groundStride;

    static void struck(LocalPlayer me, CombatEffect effect) {
        var mc = Minecraft.getInstance();
        boolean cleave = effect.style() == CombatEffect.Style.BOSS;
        if (effect.kind() != CombatEffect.Kind.IMPACT || !cleave && effect.style() != CombatEffect.Style.HEAVY
                || mc.player != me || mc.options.getCameraType().isFirstPerson() || mc.getCameraEntity() != me
                || !available(me) || me.getAttackStrengthScale(0) < .98F
                || me.getMainHandItem().getItem().getClass() != SwordItem.class || ModList.get().isLoaded("bettercombat")) {
            return;
        }
        var source = me.getLastDamageSource();
        if (source == null || !(me.level().getEntity(effect.entity()) instanceof DungeonEnemy enemy)
                || source.getDirectEntity() != enemy || source.getEntity() != enemy) { return; }
        var toward = enemy.position().subtract(me.position()).multiply(1, 0, 1).normalize();
        float yaw = me.yBodyRot * Mth.DEG_TO_RAD;
        if (toward.z * Mth.cos(yaw) - toward.x * Mth.sin(yaw) < .4) { return; }

        // Hurt sets speed to 1.5 even at rest. Recover the pre-hit gait from the previous speed.
        var walk = me.walkAnimation;
        float stride = Mth.cos(walk.position() * .6662F) * Math.min(.58F, walk.speed(0));
        boolean moved = !me.onGround();
        if (moved && (lastGrounded == null || lastGrounded.get() != me || groundTick != me.tickCount - 1
                || me.hurtTime < me.hurtDuration - 1)) { return; }
        var motion = new Motion(moved ? me.yo : me.getY(), toward, moved ? displacement(me) : me.getDeltaMovement());
        if (moved && !motion.launched) { return; }
        float approach = moved ? groundStride : approach(walk.position(), walk.speed(0));
        hit = new Hit(new WeakReference<>(me), new WeakReference<>(source), me.tickCount - (moved ? 1 : 0),
                me.getInventory().selected, me.getMainHandItem().getItem(), cleave, stride, approach, motion);
    }

    static float approach(float position, float priorSpeed) {
        return Mth.cos((position - priorSpeed) * .6662F) * Math.min(1, priorSpeed);
    }

    private static boolean available(LocalPlayer me) {
        return me.isAlive() && !me.isInvisible() && !me.isSpectator() && !me.isCrouching()
                && !me.isSwimming() && !me.isFallFlying() && !me.isPassenger() && !me.isSleeping()
                && !me.isAutoSpinAttack() && !me.isVisuallySwimming() && !me.isUsingItem() && !me.swinging
                && !me.getAbilities().flying && !me.isInWaterOrBubble() && !me.isInLava()
                && !me.getFeetBlockState().is(BlockTags.CLIMBABLE) && !me.hasEffect(MobEffects.LEVITATION);
    }

    // A single push can arrive between damage and the next tick. A later jump, fall or second
    // takeoff never borrows this response. Measure contact in ticks even when a frame is skipped.
    static final class Motion {
        final double floor;
        private final Vec3 toward;
        boolean launched;
        private Vec3 landing;
        private int contact = -1;

        Motion(double floor, Vec3 toward, Vec3 velocity) {
            this.floor = floor;
            this.toward = toward;
            launched = pushed(velocity);
        }

        private boolean pushed(Vec3 delta) {
            return delta.y > .035 && delta.y <= .401 && delta.dot(toward) < -.04 && delta.horizontalDistanceSqr() < .64;
        }

        boolean update(int ticks, boolean ground, Vec3 at, Vec3 delta) {
            if (ticks < 0 || delta.lengthSqr() > 1) { return false; }
            if (!launched && ticks == 1 && !ground) { launched = pushed(delta); }
            if (!launched) { return ground && ticks < 10; }
            if (ticks == 0) { return ground; }
            if (!ground) { return contact < 0 && ticks < 16 && at.y >= floor - .65 && delta.y <= .401; }
            if (contact < 0) {
                // The renderer is still interpolating from the previous airborne position.
                landing = at;
                contact = ticks + 1;
            }
            return ticks < contact + 3;
        }

        Pose pose(float age, boolean cleave, float shake, float stride, Vec3 at, float yaw) {
            float touch = contact < 0 ? -1 : age - contact;
            float rise = ease((float) (at.y - floor) / .91F) * (1 - ease(touch + 1));
            float advance = 0;
            if (touch > 0) {
                double ahead = (at.z - landing.z) * Mth.cos(yaw) - (at.x - landing.x) * Mth.sin(yaw);
                advance = Mth.clamp((float) ahead * (16 / .9375F), -3.5F, 3.5F);
            }
            return flight(age, cleave, shake, stride, rise, touch, advance);
        }
    }

    private static boolean current(LocalPlayer me) {
        var mc = Minecraft.getInstance();
        return me != null && hit.owner.get() == me && mc.player == me && mc.getCameraEntity() == me
                && !mc.options.getCameraType().isFirstPerson() && available(me)
                && me.getInventory().selected == hit.slot && me.getMainHandItem().is(hit.sword)
                && hit.source.get() != null && hit.source.get() == me.getLastDamageSource();
    }

    private static Vec3 displacement(LocalPlayer me) {
        return new Vec3(me.getX() - me.xo, me.getY() - me.yo, me.getZ() - me.zo);
    }

    static void tick(LocalPlayer me) {
        // Damage can be observed after the first physics tick. Remember only the preceding
        // grounded gait so an ordinary jump or an older fall cannot start a response.
        if (me != null && me.onGround() && !Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            if (lastGrounded == null || lastGrounded.get() != me) { lastGrounded = new WeakReference<>(me); }
            groundTick = me.tickCount;
            groundStride = Mth.cos(me.walkAnimation.position() * .6662F) * Math.min(1, me.walkAnimation.speed());
        }
        if (hit == null) { return; }
        if (!current(me) || !hit.motion.update(me.tickCount - hit.start, me.onGround(), me.position(), displacement(me))) {
            hit = null;
        }
    }

    public static Runnable apply(PlayerModel<?> model, LivingEntity entity, float ageInTicks) {
        if (hit == null || hit.owner.get() != entity || !(entity instanceof LocalPlayer me)) { return null; }
        if (!current(me)) { hit = null; return null; }
        float partial = Mth.clamp(ageInTicks - me.tickCount, 0, 1);
        float age = me.tickCount - hit.start + partial;
        Pose pose;
        if (hit.motion.launched) {
            float yaw = Mth.rotLerp(partial, me.yBodyRotO, me.yBodyRot) * Mth.DEG_TO_RAD;
            pose = hit.motion.pose(age, hit.cleave, FxSettings.shake(), hit.approach, me.getPosition(partial), yaw);
        } else {
            float still = support(me.getX() - me.xo, me.getY() - me.yo, me.getZ() - me.zo);
            if (still == 0) {
                if (age >= 1) { hit = null; }
                return null;
            }
            pose = sample(age, hit.cleave, still, FxSettings.shake(), hit.stride);
        }
        if (pose.weight == 0) { return null; }
        var reset = CounterStance.save(model);
        pose.apply(model, me.getMainArm() == HumanoidArm.RIGHT ? 1 : -1);
        return reset;
    }

    static float support(double dx, double dy, double dz) {
        return 1 - ease(((float) Math.sqrt(dx * dx + dy * dy + dz * dz) - .025F) / .11F);
    }

    private static float ease(float u) {
        float t = Mth.clamp(u, 0, 1);
        return t * t * (3 - 2 * t);
    }

    // The sweep turns the chest across the hit. A descending cleave drives it back,
    // then folds it forward as the heel lands. The sword trails the shoulder.
    static Pose sample(float age, boolean cleave, float still, float shake, float stride) {
        float t = age * (cleave ? 1 : 1.15F);
        float weight = still * (1 - ease((t - 6) / 4));
        float strength = (.72F + .28F * shake) * weight;
        float shock = ease(t / (cleave ? 1.96F : 1.53F)) * (1 - ease((t - 2.13F) / 3.45F));
        float catchUp = ease((t - .65F) / 2.10F) * (1 - ease((t - 3.36F) / 3.30F));
        float fold = ease((t - 2.35F) / 2.85F) * (1 - ease((t - 5.36F) / 3.38F));
        float foot = ease((t - .36F) / 2.50F) * (1 - ease((t - 5.51F) / 4.12F));
        float back = (cleave ? 3.42F : 2.15F) * (.46F * shock + .54F * catchUp + .19F * fold) * strength;
        float drop = (cleave ? 1.10F : .60F) * (.28F * shock + .72F * catchUp + .77F * fold) * strength;
        float step = (cleave ? 6.30F : 4.75F) * foot * still;
        float lift = 3.42F * foot * (1 - foot) * still;
        var legs = new CounterStance(weight, 0, 0, -back, drop, -step, lift);
        return new Pose(weight, legs, stride * (1 - ease(t / 2.55F)),
                strength * ((cleave ? -.575F : -.338F) * shock + (cleave ? .235F : .126F) * fold),
                strength * ((cleave ? .18F : .57F) * shock - (cleave ? .10F : .19F) * fold),
                strength * (cleave ? -.046F : -.215F) * catchUp,
                strength * ((cleave ? -.19F : -.11F) * shock + (cleave ? .35F : .18F) * catchUp + .18F * fold),
                strength * ((cleave ? .51F : .30F) * catchUp - .24F * fold),
                strength * (cleave ? .65F : .47F) * shock, strength * (catchUp + .31F * fold), null);
    }

    // Let the feet trail the push, reach down on descent and take the load only when the
    // interpolated player reaches the floor. The swing never follows the synthetic hurt gait.
    static Pose flight(float age, boolean cleave, float shake, float stride, float rise, float touch, float advance) {
        float weight = 1 - ease((touch - .51F) / 2.45F);
        float strength = (.72F + .28F * shake) * weight;
        float shock = ease(age / (cleave ? 1.96F : 1.34F)) * (1 - ease((age - 2.15F) / 4.1F));
        float follow = ease((age - .6F) / 2.15F) * (1 - ease((age - 3.3F) / 4.3F));
        float reach = ease((age - .6F) / 3.4F);
        float absorb = ease(touch / 1.13F) * (1 - ease((touch - 1.13F) / 1.8F));
        float settle = .34F * reach * (1 - rise) + .78F * absorb;
        float lean = shock * (1 - .46F * rise) + .57F * rise;
        float twist = shock * (1 - .54F * rise) + .42F * rise;
        float back = ((cleave ? 1.45F : 1.14F) * lean - .74F * absorb) * strength;
        float drop = (.48F * shock - .45F * rise + (cleave ? 1.24F : .98F) * absorb) * strength;
        var legs = new CounterStance(weight, 0, 0, -back, drop, 0, 0);
        float carried = stride * (1 - ease(age / 3.4F));
        float toe = .64F * ease((age - 3) / 2) * (1 - ease(touch / .71F));
        float gather = rise * ease((age - 3.15F) / 4.6F);
        var feet = new Feet(stride, reach, rise, advance, absorb, toe, gather, cleave);
        return new Pose(weight, legs, carried,
                strength * ((cleave ? -.575F : -.36F) * lean + (cleave ? .30F : .21F) * settle),
                strength * ((cleave ? .18F : .57F) * twist - (cleave ? .09F : .19F) * settle),
                strength * (cleave ? -.055F : -.215F) * (follow + .28F * rise),
                strength * ((cleave ? -.19F : -.11F) * shock + .28F * follow + .21F * settle),
                strength * ((cleave ? .48F : .31F) * follow - .32F * settle),
                strength * ((cleave ? .66F : .52F) * lean + .25F * settle),
                strength * (follow + .35F * rise + .31F * settle), feet);
    }

    private record Feet(float stride, float reach, float rise, float advance, float absorb,
                        float toe, float gather, boolean cleave) {
        void apply(ModelPart leg, int side, int sign, CounterStance hips, float carried) {
            boolean rear = side == (Math.abs(stride) < .09F ? sign : Math.signum(stride));
            float brace = reach * (1 - rise);
            float step = rear ? .26F * brace + .045F * rise : -.24F * brace - (cleave ? .68F : .56F) * rise;
            float travel = advance * (rear ? .31F : 1);
            step += (rear ? .085F : .13F) * gather;
            float angle = step + side * 1.4F * carried + (travel + hips.forward()) / 11.7F;
            float lift = rear ? .94F * absorb * ease(Math.abs(advance) / 2) : toe;
            leg.xRot = Mth.lerp(hips.weight(), leg.xRot, angle);
            // The boots extend to meet the floor. In the air the leg keeps its ordinary length.
            float down = 12 - hips.drop() - lift - 2 * Math.abs(Mth.sin(leg.xRot));
            float scale = Mth.clamp(down / (12 * Mth.cos(leg.xRot)), .82F, 1.04F);
            leg.y += hips.drop();
            leg.z -= hips.forward();
            leg.yScale *= Mth.lerp(ease(hips.weight() / .32F) * (1 - rise), 1, scale);
        }
    }

    record Pose(float weight, CounterStance legs, float stride, float pitch, float turn, float bank, float nod,
                float drop, float brace, float spread, Feet feet) {
        void apply(PlayerModel<?> model, int sign) {
            var chest = new Matrix3f().rotationX(pitch).rotateZ(bank).rotateY(turn);
            var neck = chest.transform(new Vector3f(0, -12, 0)).add(0, 12 + legs.drop(), -legs.forward());
            var angles = chest.getEulerAnglesZYX(new Vector3f());
            model.body.setPos(neck.x, neck.y, neck.z);
            model.body.setRotation(angles.x, angles.y, angles.z);
            model.head.setPos(neck.x, neck.y, neck.z);
            model.head.xRot += nod;
            model.head.zRot += bank * .66F;
            shoulder(model.rightArm, neck, chest, 1, sign > 0);
            shoulder(model.leftArm, neck, chest, -1, sign < 0);
            if (feet == null) {
                legs.leg(model.rightLeg, sign > 0, weight);
                legs.leg(model.leftLeg, sign < 0, weight);
                model.rightLeg.xRot += 1.4F * stride * weight;
                model.leftLeg.xRot -= 1.4F * stride * weight;
            } else {
                feet.apply(model.rightLeg, 1, sign, legs, stride);
                feet.apply(model.leftLeg, -1, sign, legs, stride);
            }
            model.hat.copyFrom(model.head);
            model.jacket.copyFrom(model.body);
            model.rightPants.copyFrom(model.rightLeg);
            model.leftPants.copyFrom(model.leftLeg);
            model.rightSleeve.copyFrom(model.rightArm);
            model.leftSleeve.copyFrom(model.leftArm);
        }

        private void shoulder(ModelPart arm, Vector3f neck, Matrix3f chest, int side, boolean sword) {
            CounterStance.shoulder(arm, neck, chest, side);
            float carried = -side * stride;
            arm.xRot = Mth.lerp(weight, arm.xRot, sword ? -.314F + carried * .5F : carried) + (sword ? drop : -brace);
            arm.zRot += side * (sword ? .38F : .51F) * spread;
            arm.yRot += turn * .50F;
        }
    }
}
