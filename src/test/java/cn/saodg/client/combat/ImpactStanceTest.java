package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ImpactStanceTest {
    private static PlayerModel<?> player(boolean slim) {
        var mesh = PlayerModel.createMesh(CubeDeformation.NONE, slim);
        return new PlayerModel<>(LayerDefinition.create(mesh, 64, 64).bakeRoot(), slim);
    }

    @Test void travelReleasesTheFooting() {
        assertEquals(1, ImpactStance.support(0, 0, 0));
        assertEquals(1, ImpactStance.support(.015, -.01, .01));
        assertEquals(.5F, ImpactStance.support(.08, 0, 0), 1e-5);
        assertEquals(0, ImpactStance.support(.12, .076, 0));
        assertEquals(0, ImpactStance.support(0, .16, 0));
        assertEquals(0, ImpactStance.support(0, 0, -.23));
    }

    @Test void guardAndCleaveReadDifferentlyAtEveryStrength() {
        for (float shake : new float[]{0, .25F, 1}) {
            var light = ImpactStance.sample(1.50F, false, 1, shake, 0);
            var heavy = ImpactStance.sample(2, true, 1, shake, 0);
            assertTrue(light.turn() > 2.5F * heavy.turn());
            assertTrue(heavy.pitch() < 1.6F * light.pitch());
            assertTrue(heavy.pitch() < -.40F);
            assertTrue(ImpactStance.sample(5.66F, true, 1, shake, 0).pitch() > .15F);
            assertEquals(0, ImpactStance.sample(9, false, 1, shake, 0).weight());
            assertTrue(ImpactStance.sample(9, true, 1, shake, 0).weight() > 0);
        }
    }

    @Test void plantedSoleAndRearStepStayOnTheFloor() {
        for (boolean cleave : new boolean[]{false, true}) {
            for (float shake : new float[]{0, 1}) {
                for (int k = 0; k <= 600; k++) {
                    var p = ImpactStance.sample(k / 60F, cleave, 1, shake, 0);
                    for (boolean rear : new boolean[]{false, true}) {
                        var leg = p.legs().leg(rear);
                        float length = 12 * leg.scale();
                        double floor = p.legs().drop() + length * Math.cos(leg.angle()) + 2 * Math.abs(Math.sin(leg.angle()));
                        assertEquals(12 - (rear ? p.legs().lift() : 0), floor, 1e-4);
                        assertEquals(rear ? -p.legs().step() : 0, length * Math.sin(leg.angle()) - p.legs().forward(), 1e-4);
                        assertTrue(leg.scale() > .78F && leg.scale() < 1.15F);
                    }
                    if (k >= 180 && k <= 281) { assertEquals(0, p.legs().lift(), 1e-6); }
                }
            }
        }
    }

    private static Vector3f weaponPoint(ModelPart arm, int side, boolean slim, float point) {
        // Vanilla handheld transform, including the offset for the slim model.
        var stack = new PoseStack();
        if (slim) { stack.translate(side * .5F / 16, 0, 0); }
        arm.translateAndRotate(stack);
        stack.mulPose(Axis.XP.rotationDegrees(-90));
        stack.mulPose(Axis.YP.rotationDegrees(180));
        stack.translate(side / 16F, .125F, -.625F);
        stack.translate(0, .25F, .5F / 16);
        stack.mulPose(new Quaternionf().rotationXYZ(0, (float) Math.toRadians(-90), (float) Math.toRadians(55)));
        stack.scale(.85F, .85F, .85F);
        return stack.last().pose().transformPosition(new Vector3f(point, point, 0)).mul(16);
    }

    @Test void shouldersGripAndHipsTravelTogetherAndTheModelIsRestored() {
        for (boolean slim : new boolean[]{false, true}) {
            var m = player(slim);
            for (int sign : new int[]{-1, 1}) {
                for (boolean cleave : new boolean[]{false, true}) {
                    var sword = sign == 1 ? m.rightArm : m.leftArm;
                    var sleeve = sign == 1 ? m.rightSleeve : m.leftSleeve;
                    Vector3f last = null;
                    for (int k = 0; k <= 30; k++) {
                        var p = ImpactStance.sample(k / 3F, cleave, 1, 1, 0);
                        m.body.z = 1.3F;
                        m.body.zRot = -.02F;
                        m.head.zRot = .01F;
                        m.rightLeg.xRot = 1.4F;
                        m.leftLeg.xRot = -1.4F;
                        m.leftPants.z = -2;
                        var reset = CounterStance.save(m);
                        p.apply(m, sign);
                        var stack = new PoseStack();
                        m.body.translateAndRotate(stack);
                        var pivot = stack.last().pose().transformPosition(new Vector3f(0, .75F, 0)).mul(16);
                        assertEquals(0, pivot.x, 1e-4);
                        assertEquals(12 + p.legs().drop(), pivot.y, 1e-4);
                        assertEquals(-p.legs().forward(), pivot.z, 1e-4);
                        var joint = stack.last().pose().transformPosition(new Vector3f(-5 * sign / 16F, 2 / 16F, 0)).mul(16);
                        assertEquals(0, joint.distance(sword.x, sword.y, sword.z), 1e-4);
                        assertEquals(sword.z, sleeve.z);
                        assertEquals(m.head.z, m.hat.z);
                        assertEquals(m.body.zRot, m.jacket.zRot);
                        assertEquals(m.leftLeg.yScale, m.leftPants.yScale);
                        var point = weaponPoint(sword, sign, slim, .4375F);
                        assertTrue(point.isFinite() && point.y < 23.5F, point.toString());
                        if (last != null) { assertTrue(point.distance(last) < 5.1F, k + " " + point.distance(last)); }
                        last = point;
                        reset.run();
                        assertEquals(0, sword.z);
                        assertEquals(-2, m.leftPants.z);
                        assertEquals(1.3F, m.body.z);
                        assertEquals(-.02F, m.body.zRot);
                        assertEquals(.01F, m.head.zRot);
                        assertEquals(1, m.leftLeg.yScale);
                        assertEquals(1.4F, m.rightLeg.xRot);
                    }
                }
            }
        }
    }

    @Test void openingPreservesTheLastRealStrideAndReturnsToIdle() {
        for (boolean cleave : new boolean[]{false, true}) {
            for (float stride : new float[]{-.28F, 0, .28F}) {
                var m = player(false);
                m.rightLeg.xRot = 1.4F;
                m.leftLeg.xRot = -1.4F;
                ImpactStance.sample(0, cleave, 1, 1, stride).apply(m, 1);
                assertEquals(1.4F * stride, m.rightLeg.xRot, 1e-6);
                assertEquals(-1.4F * stride, m.leftLeg.xRot, 1e-6);
                var end = ImpactStance.sample(10, cleave, 1, 1, stride);
                assertEquals(0, end.weight());
                assertEquals(0, end.legs().step(), 1e-6);
                assertEquals(0, end.turn(), 1e-6);
                assertEquals(0, end.pitch(), 1e-6);
            }
        }
    }

    private static final Vec3 TOWARD = new Vec3(0, 0, -1);
    private static final Vec3 PUSH = new Vec3(0, .36075, .397625);

    @Test void onlyAnUpwardPushAwayFromTheAttackerCanLeaveTheFloor() {
        for (Vec3 movement : new Vec3[]{Vec3.ZERO, new Vec3(0, 0, .21), new Vec3(0, -.1, .32),
                new Vec3(0, .42, .16), new Vec3(.3, .32, 0), new Vec3(0, .36, -.4)}) {
            var motion = new ImpactStance.Motion(0, TOWARD, movement);
            assertFalse(motion.launched);
            assertFalse(motion.update(1, false, movement, movement));
        }
        var actual = new ImpactStance.Motion(0, TOWARD, PUSH);
        assertTrue(actual.launched);
        assertTrue(actual.update(1, false, PUSH, PUSH));
        assertFalse(actual.update(2, false, PUSH, new Vec3(0, .42, 0)));
        assertFalse(actual.update(2, false, new Vec3(0, -.7, 0), new Vec3(0, -.2, 0)));
        assertFalse(actual.update(2, true, Vec3.ZERO, new Vec3(0, 0, 4)));
        assertFalse(actual.update(16, false, PUSH, Vec3.ZERO));
    }

    @Test void aLateImpulseHasOneTickAndOneLanding() {
        var delayed = new ImpactStance.Motion(0, TOWARD, Vec3.ZERO);
        assertTrue(delayed.update(0, true, Vec3.ZERO, Vec3.ZERO));
        assertTrue(delayed.update(1, false, PUSH, PUSH));
        assertTrue(delayed.launched);
        assertTrue(delayed.update(10, true, Vec3.ZERO, new Vec3(0, -.304, 0)));
        assertFalse(delayed.update(11, false, PUSH, PUSH));
        assertTrue(delayed.update(13, true, Vec3.ZERO, Vec3.ZERO));
        assertFalse(delayed.update(14, true, Vec3.ZERO, Vec3.ZERO));
        var walking = new ImpactStance.Motion(0, TOWARD, Vec3.ZERO);
        assertFalse(walking.update(2, false, PUSH, PUSH));
    }

    @Test void keepTheApproachButNeverInheritTheHurtGait() {
        float previous = ImpactStance.approach(21.313284F, .609312F);
        assertEquals(.20F, previous, .02F);
        assertEquals(0, ImpactStance.approach(16.7F, 0));
        for (int sign : new int[]{-1, 1}) {
            var m = player(false);
            m.rightLeg.xRot = 1.4F;
            m.leftLeg.xRot = -1.4F;
            var reset = CounterStance.save(m);
            ImpactStance.flight(0, true, 1, previous, 0, -1, 0).apply(m, sign);
            assertEquals(1.4F * previous, m.rightLeg.xRot, 1e-5);
            assertEquals(-1.4F * previous, m.leftLeg.xRot, 1e-5);
            reset.run();
            var crest = ImpactStance.flight(6, true, 1, previous, 1, -1, 0);
            assertEquals(1, crest.weight());
            crest.apply(m, sign);
            assertTrue(m.rightLeg.xRot > m.leftLeg.xRot);
            assertEquals(1, m.rightLeg.yScale);
            assertEquals(1, m.leftLeg.yScale);
        }
    }

    private static double floor(ModelPart p) {
        return 24 - p.y - 12 * p.yScale * Math.cos(p.xRot) - 2 * Math.abs(Math.sin(p.xRot));
    }

    @Test void heelAndToeMeetTheRenderedFloorBeforeTheChase() {
        for (int crossing : new int[]{5, 10, 12}) {
            var path = new ImpactStance.Motion(0, TOWARD, PUSH);
            assertTrue(path.update(1, false, PUSH, PUSH));
            assertTrue(path.update(crossing, true, Vec3.ZERO, new Vec3(0, -.1, 0)));
            for (int sign : new int[]{-1, 1}) {
                for (boolean cleave : new boolean[]{false, true}) {
                    var m = player(false);
                    var rear = sign == 1 ? m.rightLeg : m.leftLeg;
                    var front = sign == 1 ? m.leftLeg : m.rightLeg;
                    var save = CounterStance.save(m);
                    var incoming = path.pose(crossing, cleave, 1, 0, new Vec3(0, .3, 0), 0);
                    assertEquals(1, incoming.weight());
                    var plant = path.pose(crossing + 1, cleave, 1, 0, Vec3.ZERO, 0);
                    plant.apply(m, sign);
                    assertEquals(0, floor(rear), .002);
                    assertTrue(floor(front) > .56);
                    save.run();
                    var catchUp = path.pose(crossing + 2, cleave, 1, 0, new Vec3(0, 0, .1), 0);
                    catchUp.apply(m, sign);
                    assertTrue(catchUp.pitch() > plant.pitch());
                    assertTrue(floor(rear) > .62);
                    assertEquals(0, floor(front), .002);
                    assertTrue(catchUp.legs().drop() > .75F);
                    save.run();
                    assertEquals(0, path.pose(crossing + 4, cleave, 1, 0, Vec3.ZERO, 0).weight());
                }
            }
        }
    }

    @Test void airborneSweepAndCleaveRetainDifferentWeight() {
        for (float shake : new float[]{0, .25F, 1}) {
            var sweep = ImpactStance.flight(2, false, shake, 0, .34F, -1, 0);
            var cleave = ImpactStance.flight(2, true, shake, 0, .34F, -1, 0);
            assertTrue(sweep.turn() > 2.5 * cleave.turn());
            assertTrue(cleave.pitch() < 1.5 * sweep.pitch());
            assertTrue(cleave.pitch() < -.39F);
            var crest = ImpactStance.flight(6, true, shake, 0, 1, -1, 0);
            assertTrue(crest.pitch() < -.21F);
            assertEquals(1, crest.weight());
            var recovery = ImpactStance.flight(12, true, shake, 0, 0, 1, 1.65F);
            assertTrue(recovery.pitch() > .18F);
        }
    }

    @Test void aFullArcHasOneContinuousGripAndRestoresEveryLayer() {
        for (boolean slim : new boolean[]{false, true}) {
            var m = player(slim);
            for (boolean cleave : new boolean[]{false, true}) {
                for (int sign : new int[]{-1, 1}) {
                    var sword = sign == 1 ? m.rightArm : m.leftArm;
                    Vector3f last = null;
                    for (int k = 0; k <= 42; k++) {
                        float age = k / 3F;
                        float touch = age - 11;
                        float height = Math.max(0, .04F * (age - 1) * (11 - age));
                        float rise = height * height * (3 - 2 * height);
                        var p = ImpactStance.flight(age, cleave, 1, .20F, rise, touch, Math.max(0, touch * 1.1F));
                        m.rightLeg.xRot = age < 10 ? 1.4F : .1F;
                        m.leftLeg.xRot = -m.rightLeg.xRot;
                        float prior = m.rightLeg.xRot;
                        var save = CounterStance.save(m);
                        p.apply(m, sign);
                        var point = weaponPoint(sword, sign, slim, .4375F);
                        if (last != null) { assertTrue(point.distance(last) < 5, k + " " + point.distance(last)); }
                        assertTrue(point.isFinite() && point.y < 23.5F);
                        assertTrue(Math.abs(m.rightLeg.xRot - m.leftLeg.xRot) < .86F);
                        assertEquals(m.rightLeg.yScale, m.rightPants.yScale);
                        assertEquals(m.leftLeg.yScale, m.leftPants.yScale);
                        assertEquals(m.leftArm.xRot, m.leftSleeve.xRot);
                        assertEquals(m.rightArm.zRot, m.rightSleeve.zRot);
                        assertEquals(m.body.yRot, m.jacket.yRot);
                        assertEquals(m.head.z, m.hat.z);
                        last = point;
                        save.run();
                        assertEquals(prior, m.rightLeg.xRot);
                        assertEquals(1, m.rightPants.yScale);
                        assertEquals(0, m.head.z);
                    }
                }
            }
        }
    }
}
