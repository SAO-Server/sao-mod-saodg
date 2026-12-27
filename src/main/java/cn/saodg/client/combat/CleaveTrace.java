package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The descending edge drives a cut out from the leading boot. Chips and sparks use the same contact points. */
final class CleaveTrace {
    private static final Vector3f CUT = new Vector3f(.042F, .023F, .019F);
    private static final Vector3f STONE = new Vector3f(.68F, .59F, .47F);
    private static final Vector3f IVORY = new Vector3f(1, .96F, .81F);

    // Fraction of the swing, fraction of reach, half-width on a six-block cleave.
    private static final double[][] EDGE = {
            {.34, .18, 0}, {.435, .25, .060}, {.54, .24, .105}, {.58, .32, .064},
            {.65, .38, .156}, {.70, .46, .102}, {.765, .56, .171}, {.82, .65, .084},
            {.855, .74, .180}, {.89, .85, .141}, {.93, .925, .062}, {.96, .979, 0}
    };

    record Point(double side, double along, double half, double tick) {
        /** Use the struck tread, including the lower half of a stair. Never throw stones from empty air. */
        Vec3 contact(CombatCue cue) {
            var at = cue.effect.point(side, along);
            var offset = at.subtract(cue.effect.origin());
            double y = cue.ground.surface(offset.x, offset.z);
            return Double.isFinite(y) ? at.add(0, y, 0) : null;
        }
    }
    private record Lip(Point at, double nx, double nz, float fraction) {
        double x(double offset) { return at.side + nx * offset; }
        double z(double offset) { return at.along + nz * offset; }
    }
    private record Split(Lip a, Lip b, boolean deep) {}

    private final List<Split> splits = new ArrayList<>();
    private final List<Point> edge;

    CleaveTrace(AttackZone zone, int seed) {
        var random = new Random(seed);
        var points = new ArrayList<Point>();
        double scale = Math.min(1.25, zone.extent() / 6);
        for (var key : EDGE) {
            double angle = zone.width() * 1.06 * (1 - 2 * key[0]);
            double distance = zone.extent() * key[1] + (random.nextDouble() - .5) * key[2] * scale;
            double x = Math.sin(angle) * distance, z = Math.cos(angle) * distance;
            double half = Math.min(key[2] * scale, -zone.distance(x, z) / 2.5);
            // Invert SweepBlade.arc so the ground never opens ahead of the steel.
            double tick = 2.6 * (1 - Math.cbrt(1 - key[0])) - SweepBlade.LEAD;
            points.add(new Point(x, z, half, tick));
        }
        edge = List.copyOf(points);
        // Draw the forks first. Their broken ends lie under the continuous bevel of the main cut.
        branch(zone, random, 2, .32, .15, 5);
        branch(zone, random, 4, .09, .37, 5);
        branch(zone, random, 5, -.03, -.20, 3);
        branch(zone, random, 6, -.13, .34, 5);
        branch(zone, random, 8, .11, -.20, 4);
        branch(zone, random, 9, .02, .19, 3);
        join(edge, true);
    }

    List<Point> edge() { return edge; }

    private void branch(AttackZone zone, Random random, int root, double dx, double dz, int count) {
        var start = edge.get(root);
        var path = new ArrayList<Point>();
        for (int i = 0; i <= count; i++) {
            double t = i / (double) count;
            double bend = i == 0 ? 0 : (.14 + random.nextDouble() * .49) * (i % 2 == 0 ? 1 : -1) / count;
            double x = start.side + zone.extent() * (dx * t - dz * bend);
            double z = start.along + zone.extent() * (dz * t + dx * bend);
            double room = -zone.distance(x, z);
            if (room <= 0) { break; }
            double half = Math.min(room / 2.5, start.half * (.43 + .20 * random.nextDouble()) * (1 - t));
            path.add(new Point(x, z, half, start.tick + t * .58));
        }
        join(path, false);
    }

    /** Both pieces at a bend share the same normal, including when the floor cuts them across a step. */
    private void join(List<Point> path, boolean deep) {
        Lip last = null;
        for (int i = 0; i < path.size(); i++) {
            var before = path.get(Math.max(0, i - 1));
            var after = path.get(Math.min(path.size() - 1, i + 1));
            double x = after.side - before.side, z = after.along - before.along;
            double scale = path.get(i).half / Math.max(1e-6, Math.hypot(x, z));
            var lip = new Lip(path.get(i), z * scale, -x * scale, i / (float) Math.max(1, path.size() - 1));
            if (last != null) { splits.add(new Split(last, lip, deep)); }
            last = lip;
        }
    }

    static float exposed(Point a, Point b, float age) {
        double t = Mth.clamp((age - a.tick) / (b.tick - a.tick), 0, 1);
        return (float) (t * t * (3 - 2 * t));
    }

    /** Cool the thin tips first. Shared vertices recede together across bends. */
    static float branchFade(float fraction, float age) {
        float t = Mth.clamp((age + 3 * fraction - 4.5F) / 3.2F, 0, 1);
        return 1 - t * t * (3 - 2 * t);
    }

    void paint(Drape floor, CombatCue cue, float age, float left) {
        if (left <= 0 || age > 24) { return; }
        float flash = FxSettings.flash();
        boolean plain = FxSettings.quality() == FxSettings.LIGHT;
        var colors = CombatPalette.embers(cue);
        for (var cut : splits) {
            var a = cut.a.at;
            var b = cut.b.at;
            float since = (float) (age - a.tick);
            if (since <= 0) { continue; }
            float depth = (float) Math.min(1, (a.half + b.half) * 3.6);
            float opacity = left * exposed(a, b, age) * Mth.clamp(1.5F - since / (5 + 10 * depth), 0, 1);
            if (opacity < .005F) { continue; }
            band(floor.tint(CUT, .94F * opacity), cut, -1, 1, 1, 1, age);
            band(floor.tint(STONE, .68F * opacity), cut, 1, 1.68, 1, 0, age);
            if (cut.deep) { band(floor.tint(CUT, .56F * opacity), cut, -2.45, -1, 0, 1, age); }
            float heat = opacity * CombatCue.alight(age) * (.52F + .48F * flash);
            if (heat > .005F) {
                band(floor.tint(colors.hot(), heat), cut, -.62, .78, .68, 1, age);
                if (!plain && cut.deep) {
                    band(floor.tint(colors.blast(), .55F * heat), cut, .78, 2.45, 1, 0, age);
                    band(floor.tint(IVORY, heat * flash), cut, .02, .53, 1, 1, age);
                }
            }
            // The hottest spots cool to dull copper as the two lips fall back together.
            if (cut.deep && since > .55F) {
                float ember = opacity * depth * (1 - CombatCue.alight(age)) * Mth.clamp(1 - since / 8, 0, 1);
                band(floor.tint(colors.tint(), ember), cut, -.32, .61, .62, 1, age);
            }
        }
    }

    private static void band(Drape floor, Split cut, double lo, double hi, double lowAlpha, double highAlpha, float age) {
        var a = cut.a;
        var b = cut.b;
        float from = cut.deep ? 1 : branchFade(a.fraction, age);
        float to = cut.deep ? 1 : branchFade(b.fraction, age);
        floor.quad(a.x(lo), a.z(lo), lowAlpha * from, b.x(lo), b.z(lo), lowAlpha * to,
                b.x(hi), b.z(hi), highAlpha * to, a.x(hi), a.z(hi), highAlpha * from);
    }
}
