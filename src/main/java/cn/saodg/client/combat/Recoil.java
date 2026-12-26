package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How a struck player's view is thrown: along the blow, within a tick and a half, then back past the middle once. It says from
 * where and how hard, which a shaking picture does not. The game tilts the view for any damage by the same amount; this goes the
 * same way, so the two add up instead of cancelling out, and it carries the weight.
 */
record Recoil(float pitch, float yaw, float roll, int start, boolean quick) {
    private Recoil(float pitch, float yaw, float roll, int start) { this(pitch, yaw, roll, start, false); }

    /** A low cut tugs the head sideways and lets go before the heavy overhead recovery. */
    float motion(float age) { return swing(quick ? age * 1.52F : age); }

    static final int TICKS = 11;
    static final Recoil NONE = new Recoil(0, 0, 0, Integer.MIN_VALUE / 2);
    private static final float DEGREES = 2.6F;

    static float swing(float age) {
        if (age <= 0 || age >= TICKS) { return 0; } if (age < 1.5F) { return Mth.sin(age / 1.5F * Mth.HALF_PI); }
        float t = age - 1.5F, rest = 1 - t / (TICKS - 1.5F); return (float) Math.exp(-t * .30) * Mth.cos(t * .58F) * Math.min(1, rest * 3);
    }
    /** 1 for the sweep of an ordinary guard, 2 for a charging boss. */
    static float weight(CombatEffect effect) {
        boolean boss = effect.style() == CombatEffect.Style.BOSS;
        return switch (effect.zone().shape()) { case CONE -> boss ? 1.5F : 1; case CIRCLE -> boss ? 1.75F : .8F; case LANE -> boss ? 2 : .9F; };
    }
    /** Level direction in which a blow throws whoever stands at this place of its frame, in the world. */
    static Vec3 way(CombatEffect effect, double side, double along) {
        double length = Math.hypot(side, along), outSide = length < .4 ? 0 : side / length, outAlong = length < .4 ? 1 : along / length;
        double x = switch (effect.zone().shape()) { case CIRCLE -> outSide; case CONE -> outSide * .6 - outAlong * .8; case LANE -> Math.signum(side) * Math.min(.5, Math.abs(side)); };
        double y = switch (effect.zone().shape()) { case CIRCLE -> outAlong; case CONE -> outAlong * .6 + outSide * .8; case LANE -> 1; };
        return effect.point(x, y).subtract(effect.origin()).normalize();
    }
    /** @param yaw where the player looks, in degrees */
    static Recoil of(CombatEffect effect, double side, double along, float yaw, float strength, int clock) {
        var way = way(effect, side, along); double lookX = -Math.sin(Math.toRadians(yaw)), lookZ = Math.cos(Math.toRadians(yaw)), ahead = way.x * lookX + way.z * lookZ, right = way.z * lookX - way.x * lookZ; float power = DEGREES * weight(effect) * strength;
        if (effect.zone().shape() == AttackZone.Shape.CONE) {
            boolean high = effect.style() == CombatEffect.Style.BOSS;
            if (effect.style() == CombatEffect.Style.HEAVY) {
                return new Recoil((float) -ahead * power * .20F, (float) right * power * 1.14F,
                        (float) -right * power * .38F, clock, true);
            }
            return new Recoil((float) -ahead * power * (high ? 1.25F : .47F),
                    (float) right * power * (high ? .42F : .85F), (float) -right * power * (high ? .65F : .52F), clock);
        }
        // Struck from the front the body folds over the blow and the view drops; struck in the back the head is left behind.
        return new Recoil((float) -ahead * power, (float) right * power * .55F, (float) -right * power * .9F, clock);
    }
    /**
     * A charge throws whoever it hits off its shoulder, not down its lane: the view tips over to one side, far more than after any
     * other blow, while the head is wrenched round to the side where the body goes past, see {@link ChargeRun#turned}. It starts once
     * that body has stood still at them, see {@link ChargeRun#HOLD}.
     * @param side where to, as seen by the charge
     */
    static Recoil rammed(CombatEffect effect, int side, float yaw, float strength, int clock) { var tipped = thrown(effect.point(side, .30).subtract(effect.origin()).normalize(), yaw, DEGREES * weight(effect) * strength, clock); return new Recoil(tipped.pitch, -tipped.yaw * .35F, tipped.roll, clock); }
    /** It went past: the air it drags along tugs at the view for a moment, towards the lane. */
    static Recoil brushed(CombatEffect effect, double side, float yaw, float strength, int clock) { return thrown(effect.point(-Math.signum(side), .30).subtract(effect.origin()).normalize(), yaw, DEGREES * .85F * strength, clock); }
    private static Recoil thrown(Vec3 way, float yaw, float power, int clock) {
        double lookX = -Math.sin(Math.toRadians(yaw)), lookZ = Math.cos(Math.toRadians(yaw)), ahead = way.x * lookX + way.z * lookZ, right = way.z * lookX - way.x * lookZ;
        return new Recoil((float) -ahead * power, (float) right * power * 1.2F, (float) -right * power * 1.5F, clock);
    }
    /**
     * The jolt behind a guard that held. It has no injury to add to, so it goes the other way than a hit: the view is pushed back
     * and up, less than half as far, and rolls towards the shield arm.
     * @param arm -1 for a shield in the left hand, 1 for the right
     */
    static Recoil guarded(CombatEffect effect, int arm, float strength, int clock) {
        float power = DEGREES * (effect.style() == CombatEffect.Style.BOSS ? .62F : .40F) * strength; return new Recoil(-power, arm * power * .45F, arm * power * .8F, clock);
    }
    float size() { return Math.abs(pitch) + Math.abs(yaw) + Math.abs(roll); }
}
