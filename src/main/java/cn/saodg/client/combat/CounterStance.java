package cn.saodg.client.combat;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/** Model pixels only. The front boot arrives first, the sword crosses, then weight settles over that foot. */
record CounterStance(float weight, float pitch, float turn, float forward, float drop, float step, float lift) {
    private static float ease(float u) {
        float t = Mth.clamp(u, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static CounterStance sample(float age, boolean drive, float footing) {
        float brace = ease((age + 1.85F) / 1.62F) * (1 - ease((age - 2.14F) / 3.42F));
        float press = ease((age + 1.72F) / 2.00F);
        float carry = ease((age + .32F) / 1.75F);
        float release = 1 - ease((age - (drive ? 1.4F : 1.75F)) / (drive ? 3.84F : 3.59F));
        float weight = (.87F * press + .13F * carry) * release;
        float pitch = (drive ? .60F : .54F) * weight * (.78F + .22F * footing);
        float turn = ((drive ? .62F : .59F) * press + (drive ? .08F : .24F) * carry) * release;
        float shift = (drive ? 3.95F : 3.6F) * weight * footing;
        return new CounterStance(weight, pitch, turn, shift, .54F * weight * footing,
                (drive ? 7.1F : 6.5F) * brace * footing, 2.9F * brace * (1 - brace) * footing);
    }

    record Leg(float angle, float scale) {}

    // A 4-pixel-deep sole touches the floor at the lower corner. Keep its center fixed in depth.
    Leg leg(boolean leading) {
        double back = forward - (leading ? step : 0);
        double height = 12 - drop - (leading ? lift : 0);
        double down = height;
        for (int i = 0; i < 5; i++) {
            down = height - 2 * Math.abs(back) / Math.hypot(down, back);
        }
        return new Leg((float) Math.atan2(back, down), (float) (Math.hypot(down, back) / 12));
    }

    private void leg(ModelPart part, boolean leading, float planted) {
        var aim = leg(leading);
        part.y += drop;
        part.z -= forward;
        part.xRot = (1 - planted) * part.xRot + aim.angle;
        part.yScale *= aim.scale;
    }

    private static void shoulder(ModelPart arm, Vector3f neck, Matrix3f chest, int sign) {
        var joint = chest.transform(new Vector3f(-5 * sign, 2, 0)).add(neck);
        arm.setPos(joint.x, joint.y, joint.z);
    }

    /** Rotate about the pelvis. Yaw precedes pitch so the head tracks the target as the shoulders turn. */
    void apply(PlayerModel<?> model, int sign, float blend, float footing) {
        float yaw = Mth.lerp(blend, model.body.yRot, 0) - sign * turn;
        var chest = new Matrix3f().rotationX(pitch).rotateY(yaw);
        var angles = chest.getEulerAnglesZYX(new Vector3f());
        var neck = chest.transform(new Vector3f(0, -12, 0)).add(0, 12 + drop, -forward);
        model.body.setPos(neck.x, neck.y, neck.z);
        model.body.setRotation(angles.x, angles.y, angles.z);
        model.head.setPos(neck.x, neck.y, neck.z);
        model.head.xRot += .105F * weight;
        shoulder(model.rightArm, neck, chest, 1);
        shoulder(model.leftArm, neck, chest, -1);
        var other = sign > 0 ? model.leftArm : model.rightArm;
        other.xRot = Mth.lerp(weight, other.xRot, .92F);
        other.zRot = Mth.lerp(weight, other.zRot, -sign * .32F);
        leg(model.rightLeg, sign > 0, footing * blend);
        leg(model.leftLeg, sign < 0, footing * blend);
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }

    // The model is shared among players. Vanilla does not reset e.g. body.z, head.z or leg scale.
    private record Saved(ModelPart part, PartPose pose, float x, float y, float z) {
        void restore() {
            part.loadPose(pose);
            part.xScale = x;
            part.yScale = y;
            part.zScale = z;
        }
    }

    static Runnable save(ModelPart... parts) {
        var saved = new Saved[parts.length];
        for (int i = 0; i < parts.length; i++) {
            ModelPart p = parts[i];
            saved[i] = new Saved(p, p.storePose(), p.xScale, p.yScale, p.zScale);
        }
        return () -> { for (var snapshot : saved) { snapshot.restore(); } };
    }

    static Runnable save(PlayerModel<?> m) {
        return save(m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg,
                m.hat, m.jacket, m.rightSleeve, m.leftSleeve, m.rightPants, m.leftPants);
    }
}
