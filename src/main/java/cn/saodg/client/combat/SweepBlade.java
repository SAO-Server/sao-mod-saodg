package cn.saodg.client.combat;

import cn.saodg.client.GlowPass;
import cn.saodg.client.LightBrush;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.function.DoubleBinaryOperator;
import java.util.function.Supplier;

/** A short-lived blade of light in the raised hand. Its edge casts the longer crescent across the cone. */
public final class SweepBlade {
    private static final Vector3f INK = new Vector3f(.065F, .047F, .070F);
    private static final Vector3f BRONZE = new Vector3f(.40F, .18F, .055F);
    private static final Vector3f GOLD = new Vector3f(1, .59F, .09F);
    private static final Vector3f IVORY = new Vector3f(1, .97F, .93F);
    private static final Vector3f EDGE = new Vector3f(1, .85F, .47F);
    /** The weapon is moving when the contact arrives. At the first third of a tick it crosses the center. */
    static final float LEAD = .27F;
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private SweepBlade() {}

    public static void capture(Entity enemy, Supplier<Vec3> wrist) {
        for (var cue : CombatEffectsClient.CUES.values()) {
            if (cue.effect.entity() == enemy.getId() && cue.effect.zone().shape() == AttackZone.Shape.CONE
                    && cue.effect.answer() == CombatEffect.Answer.BLOCK
                    && (cue.mode == CombatCue.Mode.WINDUP || cue.mode == CombatCue.Mode.IMPACT && cue.age(CombatEffectsClient.clock(), 0) < 7)) {
                cue.wrist = wrist.get();
            }
        }
    }

    private static double smooth(double x) {
        double t = Mth.clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Front of the crescent, shared with BlastLight. */
    static double arc(double tick) {
        double left = 1 - Mth.clamp(tick / 2.6, 0, 1);
        return 1 - left * left * left;
    }

    /** Start turning with the shoulder. A stalled warning can wind up but cannot follow through. */
    static double turn(double tick) {
        return .12 * smooth((tick + 2.2) / 2.2) + .88 * arc(tick);
    }

    /** Carry both edges into the crescent during the final two ticks.
     * Even a stalled warning stops short of center. Both hands meet the same impact beat. */
    static double aim(double tick, boolean cleave) {
        double crossing = 1.0 / 3;
        double lead = cleave ? 2 : 1.94;
        if (tick <= -lead || tick >= crossing) { return tick; }
        double t = (tick + lead) / (crossing + lead);
        return (crossing + LEAD) * (cleave ? t : Math.pow(t, 1.78)) - LEAD;
    }

    /** The edge of the same crescent that BlastLight draws, including the smaller one in front of a defender. */
    static Vec3 front(CombatCue cue, Vec3 camera, double tick) {
        var zone = cue.effect.zone();
        double passing = cue.passing;
        if (passing < 0) {
            var eyes = CombatEffectsClient.local(cue.effect, camera);
            passing = BlastLight.passing(zone, eyes[0], eyes[1]);
        }
        boolean near = passing > 0;
        double age = Math.max(0, tick + LEAD);
        double share = arc(age);
        double angle = zone.width() * 1.06 * (1 - 2 * share);
        double radius = (near ? passing : zone.extent()) * outer(age);
        double height = near ? (cue.boss() ? 1.42 : 1.22) : (cue.boss() ? 1.55 : 1.12);
        double rise = rise(cue.boss(), near);
        double lift = cue.boss() && !near && cue.paving != null ? cue.paving.lift(share) : 0;
        return cue.effect.point(Math.sin(angle) * radius, Math.cos(angle) * radius)
                .subtract(camera).add(0, edgeHeight(cue.boss(), height, rise, share) + lift, 0);
    }

    /** One profile of reachable steps under the outer cleave. Only the cutting edge rides onto them. */
    record Paving(double[] offsets, double contact) {
        private static final int SAMPLES = 64;

        static Paving trace(CombatEffect effect, DoubleBinaryOperator ground) {
            double[] offsets = new double[SAMPLES + 1];
            double contact = -1;
            // Only the descending half can reach a step. Keep the profile fixed as the ribbon widens.
            for (int i = SAMPLES / 2; i <= SAMPLES; i++) {
                double s = i / (double) SAMPLES;
                double angle = effect.zone().width() * 1.06 * (1 - 2 * s);
                double radius = effect.zone().extent() * .975;
                Vec3 at = effect.point(Math.sin(angle) * radius, Math.cos(angle) * radius).subtract(effect.origin());
                double top = ground.applyAsDouble(at.x, at.z);
                if (top <= 0 || top > 1) { continue; }
                double lift = top + .16 - edgeHeight(true, 1.55, rise(true, false), s);
                if (lift <= 0) { continue; }
                if (contact < 0) { contact = s; }
                // Ease up both sides of a riser without lifting over a wall or disabling depth testing.
                for (int j = Math.max(0, i - 4); j <= Math.min(SAMPLES, i + 4); j++) {
                    offsets[j] = Math.max(offsets[j], lift * (1 - smooth(Math.abs(i - j) / 5D)));
                }
            }
            return new Paving(offsets, contact);
        }

        double lift(double through) {
            double sample = Mth.clamp(through, 0, 1) * SAMPLES;
            int index = Math.min(SAMPLES - 1, (int) sample);
            return Mth.lerp(sample - index, offsets[index], offsets[index + 1]);
        }
    }

    static double edgeHeight(boolean boss, double height, double rise, double through) {
        // A shallow rising belly keeps the edge above the guard as it turns towards the camera.
        if (!boss) { return height + rise * (.5 - through) + .52 * through * (1 - through); }
        // Keep a steep middle stroke and flatten the last handspan just above the ground.
        return Math.max(.12, height + rise * (.5 - through) + .63 * (1 - smooth(through / .58))
                - .64 * smooth((through - .36) / .51));
    }

    static double rise(boolean boss, boolean near) {
        return boss ? (near ? 1.77 : 1.73) : (near ? .48 : .42);
    }

    static double outer(double age) {
        double left = 1 - Mth.clamp(age / 3, 0, 1);
        return .98 - .05 * left * left * left;
    }

    /** Keep the near end of the swing off the camera, even at the inner edge of a melee group. */
    static double reach(Vec3 grip, Vec3 axis, double length) {
        if (grip.lengthSqr() < .78 * .78) { return 0; }
        double along = -grip.dot(axis);
        if (along <= 0) { return length; }
        double miss = Math.sqrt(Math.max(0, grip.lengthSqr() - along * along));
        return Mth.lerp(smooth((miss - .52) / .65), Math.min(length, Math.max(0, along - .78)), length);
    }

    /** Carry the tip past the shoulder and bring it back to the start of the crescent on release. */
    static double sweepDraw(double progress, double tick) {
        return smooth((progress - .12) / .76) * (1 + .70 * smooth(-tick / 3.88));
    }

    /** The point follows the rising wrist and levels before even a short warning begins its turn. */
    static double sweepLift(double progress, double tick) {
        return .16 * smooth((progress - .58) / .18) * smooth((.90 - progress) / .14)
                * smooth((-tick - 2.2) / 2.4);
    }

    static void paint(LightBrush brush, CombatCue cue, Vec3 camera, float age) {
        boolean winding = cue.mode == CombatCue.Mode.WINDUP;
        if (!winding && cue.mode != CombatCue.Mode.IMPACT) { return; }
        double tick = winding ? Math.min(0, age - cue.length()) : age;
        double life = winding ? smooth(age / 5) : 1 - smooth((age - (cue.boss() ? 2.4 : 1.6)) / (cue.boss() ? 4.6 : 5.4));
        if (life <= .01) { return; }
        Vec3 hand = cue.wrist.subtract(camera);
        // Let the point leave the rear shoulder before the wrist commits.
        double sweep = cue.boss() ? turn(tick) : .21 * smooth((tick + 3.9) / 3.9) + .79 * arc(tick);
        var forward = new Vec3(cue.effect.facingX(), 0, cue.effect.facingZ()).normalize();
        var side = new Vec3(-forward.z, 0, forward.x);
        double progress = winding ? age / cue.length() : 1;
        double draw = cue.boss() ? smooth((progress - .63) / .26) : sweepDraw(progress, tick);
        // Keep the sweep broadside as its wrist goes back. Carry the long blade
        // over the shoulder before turning it upright for the downward cut.
        double load = smooth((-tick - 1) / 3);
        double lift = smooth((progress - .26) / .62);
        double angle = (1 - 2 * sweep) * (cue.boss() ? Mth.lerp(load, 1.14 + .26 * draw, 2.1 - .12 * lift)
                : Mth.lerp(load, 1.04 + .53 * draw, 1.29 - .11 * draw));
        double raised = cue.boss() ? Mth.lerp(load, .51 + .58 * draw, .15 + .36 * lift) : .51 - draw * (.70 - .20 * draw);
        if (!cue.boss()) { raised += sweepLift(progress, tick); }
        double pitch = Mth.lerp(sweep, raised, cue.boss() ? -.48 : -.21);
        if (cue.boss() && tick > 2) { pitch -= .18 * smooth((tick - 2) / 1.8); }
        Vec3 heading = side.scale(Math.sin(angle)).add(forward.scale(Math.cos(angle)));
        Vec3 axis = heading.scale(Math.cos(pitch)).add(0, Math.sin(pitch), 0);
        Vec3 front = front(cue, camera, tick);
        double aim = aim(tick, cue.boss());
        Vec3 toWave = (aim == tick ? front : front(cue, camera, aim)).subtract(hand);
        double release = cue.boss() ? 2.1 : 3.50;
        double bind = smooth((tick + release) / release) * (1 - smooth((tick - 1.7) / 1.8));
        // A target pressed against the hand can put the near crescent behind the wrist.
        if (toWave.horizontalDistanceSqr() < .18 || toWave.dot(axis) <= 0) { bind = 0; }
        axis = axis.lerp(toWave.normalize(), bind).normalize();
        Vec3 spine = UP.subtract(axis.scale(axis.y)).normalize();
        Vec3 flat = axis.cross(spine);
        double size = cue.boss() ? 1.24 : 1;
        // Keep the crossguard at the wrist while the edge breaks up from the far end.
        double full = (cue.boss() ? 2.22 : 1.74) * (winding ? life : 1);
        double span = reach(hand, axis, Mth.lerp(bind, full, Math.min(full, toWave.length())));
        if (span < .12) { return; }
        double melt = winding ? 0 : smooth((tick - (cue.boss() ? 3.1 : 2.5)) / 2.9);
        double length = span * (1 - .68 * melt);
        double width = size * .104 * Math.min(1, span * 2) * (1 - .32 * melt);
        var guard = hand.add(axis.scale(span * .12));
        var heel = hand.add(axis.scale(span * .23));
        var point = hand.add(axis.scale(length));
        var shoulder = hand.add(axis.scale(Math.max(length * .78, span * .25)));
        if (melt > 0) { shed(brush, cue, hand, axis, spine, flat, span, melt, life); }
        var edge = spine.scale(width);
        var ridge = flat.scale(width * .48);
        float alpha = (float) Math.min(1, life * (winding || cue.boss() ? 2 : 1.28));
        // After the edge passes, let a short gold line pull away from the point.
        if (!winding && !cue.boss() && melt > 0) {
            double trail = (span - length) * melt;
            brush.with(LightBrush.STREAK, cue.seed).streak(point, point.add(axis.scale(trail)),
                    .043 * life, .004, GOLD, .68F * alpha, 0, 0);
        }
        if (!winding && tick < 2.6 && point.distanceToSqr(front) > .01 && bind > 0) {
            cast(brush, cue, tick, point, front);
        }
        // No depth writes in this pass. Draw the far side first and leave the near bevel on top.
        brush.with(LightBrush.SPIKE, 0);
        int visible = flat.dot(hand) < 0 ? 1 : -1;
        for (int face = -1; face <= 1; face += 2) {
            var offset = ridge.scale(face * visible);
            var base = heel.add(offset);
            var high = shoulder.add(offset.scale(.62));
            var back = shoulder.add(edge.scale(.73));
            var cutting = shoulder.subtract(edge);
            var lip = heel.subtract(edge.scale(1.18));
            var bevel = lip.lerp(base, .36);
            var rim = cutting.lerp(high, .28);
            // The fuller is dark on the inside. A gold step separates it from the white bevel.
            pane(brush, guard, heel.add(edge), back, point, BRONZE, EDGE, alpha);
            pane(brush, guard, base, high, point, INK, BRONZE, alpha);
            pane(brush, base, heel.add(edge.scale(.82)), shoulder.add(edge.scale(.58)), high, INK, BRONZE, alpha);
            pane(brush, high, back, point, point, GOLD, IVORY, alpha);
            pane(brush, base, bevel, rim, high, BRONZE, GOLD, alpha);
            pane(brush, bevel, lip, cutting, rim, EDGE, IVORY, alpha);
            pane(brush, high, cutting, point, point, EDGE, IVORY, alpha);
            pane(brush, guard, lip, base, heel.add(edge), GOLD, BRONZE, alpha);
            pane(brush, base, base.add(edge.scale(.21)), high, high, IVORY, GOLD, alpha);
        }
        // One swept crossguard with a lit stone in the socket.
        var cap = axis.scale(width * 1.4);
        for (int sign = -1; sign <= 1; sign += 2) {
            var wing = guard.add(edge.scale(sign * 2.55)).add(cap.scale(.55));
            var root = guard.add(edge.scale(sign * .96)).subtract(cap.scale(.32));
            pane(brush, guard, root, wing, heel, BRONZE, GOLD, alpha);
            pane(brush, heel, guard.add(edge.scale(sign)), wing, wing, EDGE, IVORY, alpha);
        }
        pane(brush, guard.subtract(cap.scale(.47)), guard.add(edge.scale(.71)), heel, guard.subtract(edge.scale(.71)), INK, BRONZE, alpha);
        brush.spike(guard, hand.subtract(axis.scale(.28)), width * .42, GOLD, alpha);
        brush.spike(guard, heel, width * .35, IVORY, alpha);
        var gleam = heel.lerp(point, smooth((tick + 7.5) / 6));
        float charge = (float) (smooth((tick + 8) / 5) * (1 - smooth((tick + 2) / 3)));
        GlowPass.light(heel, size * 2.1, GOLD, alpha * (.56 + .44 * charge));
        brush.with(LightBrush.STREAK, cue.seed).streak(heel.subtract(edge), point, width * .42, .016, EDGE, alpha * .78F, alpha * .35F, 0);
        float glint = .88F * charge * FxSettings.flash();
        if (glint > 0) {
            brush.with(LightBrush.RAYS, cue.seed).rays(gleam, Math.min(.54 * size, .115 * gleam.length()), IVORY, glint);
        }
    }

    private static void shed(LightBrush brush, CombatCue cue, Vec3 hand, Vec3 axis, Vec3 spine, Vec3 flat,
                             double span, double melt, double life) {
        int count = switch (FxSettings.quality()) { case 0 -> 3; case 1 -> 6; default -> 10; };
        for (int i = 0; i < count; i++) {
            double start = .85 * i / count;
            double age = melt - start;
            if (age <= 0) { break; }
            double drift = Math.sin(cue.seed + i * 5.3);
            double loft = (.14 + .34 * Math.cos(i * 2.8)) * age + .32 * age * age;
            Vec3 chip = hand.add(axis.scale(span * (1 - .68 * start)))
                    .add(spine.scale(loft)).add(flat.scale(drift * .33 * age));
            float alpha = (float) Math.min(life * 3.6, Math.min(1, age * 12) * (1 - .65 * age));
            Vec3 tail = chip.add(spine.scale(.11 * drift)).add(axis.scale(.13 + .09 * drift));
            brush.spike(chip, tail, .05 * (1 - .47 * age), GOLD, alpha);
            if (i % 2 == 0) { brush.spike(chip, chip.lerp(tail, .7), .025, IVORY, alpha); }
        }
    }

    /** Carry the cutting edge into the wave while keeping the connecting light clear of the eyes. */
    private static void cast(LightBrush brush, CombatCue cue, double tick, Vec3 tip, Vec3 front) {
        Vec3 direction = front.subtract(tip);
        if (reach(tip, direction.normalize(), direction.length()) < direction.length()) { return; }
        float heat = (float) (smooth(tick * 4) * (1 - smooth((tick - .8) / 1.8)));
        brush.with(LightBrush.STREAK, cue.seed).streak(tip, front, .08, .19, GOLD, heat, heat * .28F, 0);
        brush.streak(tip, front, .032, .008, IVORY, heat, heat * .6F, 3);
    }

    private static void pane(LightBrush brush, Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vector3f from, Vector3f to, float alpha) {
        // SPIKE is opaque at its widest point. All four vertices use that section.
        brush.vertex(a, from, alpha, .1, 0);
        brush.vertex(b, from, alpha, .1, 0);
        brush.vertex(c, to, alpha, .1, 0);
        brush.vertex(d, to, alpha, .1, 0);
    }
}
