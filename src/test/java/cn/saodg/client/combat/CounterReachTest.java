package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CounterReachTest {
    @Test void shouldersShowTimeLeftWithoutLightingTheCrownEarly() {
        assertEquals(0, GuardTell.fill(-.1F));
        assertEquals(0, GuardTell.fill(0F));
        assertTrue(GuardTell.fill(.7F) < .65);
        assertTrue(GuardTell.fill(.9F) < .89);
        double previous = GuardTell.fill(0);
        for (int i = 1; i <= 90; i++) {
            double next = GuardTell.fill(i / 90F);
            assertTrue(next > previous && next - previous < .02);
            previous = next;
        }
        assertEquals(1, GuardTell.fill(1F));
        assertEquals(1, GuardTell.fill(1.1F));
    }

    @Test void newLeadStaysBeforeCenterUntilRelease() {
        double last = 0;
        for (int n = -112; n <= 0; n++) {
            double t = n / 60.;
            double share = SweepBlade.arc(SweepBlade.aim(t, false) + SweepBlade.LEAD);
            assertTrue(share > last && share < .5);
            last = share;
        }
        assertTrue(SweepBlade.aim(-1.5, false) > -SweepBlade.LEAD);
        assertEquals(1. / 3., SweepBlade.aim(1. / 3., false));
    }

    @Test void wristDoesNotMoveTheGripOrOffhand() {
        for (HumanoidArm arm : HumanoidArm.values()) {
            var grip = new Vector3f(.075F, .63F, .12F);
            var from = new Vector3f(0, -1, 0);
            var to = new Vector3f(.31F, -.035F, -.93F).normalize();
            var correction = new Quaternionf().rotationTo(from, to);
            var wrist = new CounterReach.Wrist(arm, grip, correction, null, () -> {});
            var stack = new PoseStack();
            wrist.apply(arm.getOpposite(), stack);
            assertEquals(0, stack.last().pose().transformDirection(new Vector3f(from)).distance(from), 1e-6);
            wrist.apply(arm, stack);
            assertEquals(0, stack.last().pose().transformPosition(new Vector3f(grip)).distance(grip), 1e-6);
            assertEquals(0, stack.last().pose().transformDirection(new Vector3f(from)).distance(to), 1e-6);
        }
    }

    @Test void legsHoldTheRearSoleAndLandTheFrontBootBeforeTheCrossing() {
        for (boolean drive : new boolean[]{false, true}) {
            for (int i = -120; i <= 340; i++) {
                float age = i / 60F;
                var p = CounterStance.sample(age, drive, 1);
                for (boolean lead : new boolean[]{false, true}) {
                    var leg = p.leg(lead);
                    double length = 12 * leg.scale();
                    double min = p.drop() + length * Math.cos(leg.angle()) + 2 * Math.abs(Math.sin(leg.angle()));
                    assertEquals(12 - (lead ? p.lift() : 0), min, 1e-4);
                    assertEquals(lead ? -p.step() : 0, -p.forward() + length * Math.sin(leg.angle()), 1e-4);
                    assertTrue(leg.scale() > .83 && leg.scale() < 1.12);
                }
                if (age >= -.20 && age <= 2.1) {
                    assertEquals(0, p.lift(), 1e-6);
                    assertEquals(drive ? 7.1 : 6.5, p.step(), 1e-5);
                }
            }
        }
    }

    @Test void hipPivotAndSleevesRespectHandednessAndResetTheSharedPlayerModel() {
        for (boolean slim : new boolean[]{true, false}) {
            var mesh = PlayerModel.createMesh(CubeDeformation.NONE, slim);
            var model = new PlayerModel<>(LayerDefinition.create(mesh, 64, 64).bakeRoot(), slim);
            for (int sign : new int[]{1, -1}) {
                for (boolean drive : new boolean[]{false, true}) {
                    var pose = CounterStance.sample(0, drive, 1);
                    var arm = sign == 1 ? model.rightArm : model.leftArm;
                    var sleeve = sign == 1 ? model.rightSleeve : model.leftSleeve;
                    model.body.z = 1.25F;
                    model.rightLeg.yScale = .87F;
                    var reset = CounterStance.save(model);
                    pose.apply(model, sign, 1, 1);
                    assertTrue(arm.z < -9.3F && arm.z > -11.8F);
                    assertEquals(arm.z, sleeve.z);
                    assertEquals(model.body.z, model.jacket.z);
                    assertEquals(model.head.z, model.hat.z);
                    assertEquals(model.rightLeg.yScale, model.rightPants.yScale);
                    var stack = new PoseStack();
                    model.body.translateAndRotate(stack);
                    var hips = stack.last().pose().transformPosition(new Vector3f(0, .75F, 0)).mul(16);
                    assertEquals(0, hips.x, 1e-4);
                    assertEquals(12 + pose.drop(), hips.y, 1e-4);
                    assertEquals(-pose.forward(), hips.z, 1e-4);
                    reset.run();
                    assertEquals(1.25F, model.body.z);
                    assertEquals(.87F, model.rightLeg.yScale);
                    assertEquals(0, model.head.z);
                    assertEquals(0, arm.z);
                }
            }
        }
    }

    @Test void footworkYieldsToMovementAndTheShoulderContinuesAfterContact() {
        for (boolean drive : new boolean[]{false, true}) {
            var middle = CounterStance.sample(0, drive, 1);
            var after = CounterStance.sample(1.3F, drive, 1);
            assertTrue(after.forward() > middle.forward() + .35F);
            assertTrue(after.turn() > middle.turn());
            assertTrue(after.pitch() > middle.pitch());
            for (float age : new float[]{-2, 5.6F}) {
                var idle = CounterStance.sample(age, drive, 1);
                assertEquals(0, idle.weight());
                assertEquals(0, idle.pitch());
                assertEquals(0, idle.turn());
                assertEquals(0, idle.step());
            }
            var running = CounterStance.sample(0, drive, 0);
            assertEquals(0, running.forward());
            assertEquals(0, running.drop());
            assertEquals(0, running.step());
            assertEquals(1, running.leg(true).scale());
        }
        assertEquals(.065, CounterReach.extension(-1, 1), 1e-6);
        assertEquals(.385, CounterReach.extension(1.9, 1), 1e-6);
        assertEquals(0, CounterReach.extension(1.9, 0), 1e-6);
    }

    @Test void lateConfirmationKeepsTheSameClockAndSpreadsTheStepAcrossFrames() {
        for (boolean drive : new boolean[]{false, true}) {
            var previous = CounterStance.sample(-2, drive, 1);
            for (int i = 1; i <= 6; i++) {
                float swing = i / 3F;
                float age = i < 5 ? CounterReach.drawAge(swing) : swing - 2;
                var current = CounterStance.sample(age, drive, 1);
                assertTrue(current.step() >= previous.step());
                assertTrue(current.step() - previous.step() < 2.3F);
                assertTrue(current.pitch() >= previous.pitch());
                assertTrue(current.pitch() - previous.pitch() < .14F);
                assertTrue(current.forward() - previous.forward() < .92F);
                assertEquals(swing - 2, age, .008F);
                previous = current;
            }
            assertEquals(CounterStance.sample(0, drive, 1), previous);
        }
    }

    @Test void missedPreparationNeverCrossesAndNeverLeavesATrail() {
        CounterReach.beginFrame();
        float last = -2;
        for (int i = 0; i <= 360; i++) {
            float tick = i / 60F;
            float age = CounterReach.drawAge(tick);
            assertTrue(age <= -.5F && age >= -2);
            assertTrue(Math.abs(age - last) <= .017F);
            assertTrue(tick <= 1.75F ? age >= last : age <= last);
            if (tick >= 4) {
                var pose = CounterStance.sample(age, true, 1);
                assertEquals(0, pose.step());
                assertEquals(0, pose.pitch());
            }
            last = age;
        }
        var wrist = new CounterReach.Wrist(HumanoidArm.RIGHT, new Vector3f(), new Quaternionf(), null, () -> {});
        wrist.apply(HumanoidArm.RIGHT, new PoseStack());
        assertFalse(CounterReach.pending());
    }
}
