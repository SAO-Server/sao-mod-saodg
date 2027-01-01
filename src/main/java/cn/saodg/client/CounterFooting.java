package cn.saodg.client;

/** A stationary enemy can receive a full walk animation from hurt even when the feet have not travelled. */
final class CounterFooting {
    private CounterFooting() {}

    static float support(float age, float duration, double dx, double dy, double dz) {
        float speed = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float still = 1 - AttackPose.smooth((speed - .015F) / .09F);
        float hold = 1 - AttackPose.smooth((age - duration + 3) / 3);
        return still * hold;
    }

    /** Keep the left sole at rest and let the right boot take the authored recovery step. */
    static AttackPose.Leg leg(AttackPose pose, boolean right) {
        var feet = pose.stance();
        float lean = pose.lean();
        // setupRotations moves its pivot from the soles to the hips as the stance takes over.
        float offset = 12 * (1 - feet.weight());
        float advance = feet.forward() + offset * (float) Math.sin(lean);
        float drop = feet.drop() + offset * (1 - (float) Math.cos(lean));
        // The open pose already has its left toe half a pixel ahead and its right heel behind.
        // Keep the toe where it was and carry the heel into the authored step as the stance takes over.
        if (!right) { advance -= .50F; }
        float step = feet.step() - 1.75F * (1 - feet.weight());
        var brace = new AttackPose.Stance(0, feet.across(), advance, drop,
                right ? feet.spread() : 0, step, feet.lift());
        return brace.leg(right, lean);
    }
}
