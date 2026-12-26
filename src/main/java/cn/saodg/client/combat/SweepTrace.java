package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The pressure under a level swing scores three tapering curves in the direction the blade passes. */
final class SweepTrace {
    private static final Vector3f CUT = new Vector3f(.045F, .028F, .016F);
    private static final Vector3f LIP = new Vector3f(.54F, .45F, .39F);
    private static final Vector3f GLINT = new Vector3f(1, .93F, .69F);

    private SweepTrace() {}

    /** Each segment stores its angular progress at the leading end. A common radial normal joins the two lips. */
    static List<ZoneShapes.Crack> grooves(AttackZone zone, int seed) {
        var result = new ArrayList<ZoneShapes.Crack>();
        var random = new Random(seed);
        for (int line = 0; line < 3; line++) {
            double radius = zone.extent() * (.48 + line * .176);
            double start = .06 + .065 * line, end = .89 + .035 * line;
            double bend = random.nextDouble() * Math.PI * 2;
            int parts = Mth.clamp((int) Math.ceil(2 * zone.width() * (end - start) * radius / .30), 8, 24);
            double lastX = 0, lastZ = 0, lastWidth = 0;
            for (int i = 0; i <= parts; i++) {
                double t = i / (double) parts, share = Mth.lerp(t, start, end), angle = zone.width() * (1 - 2 * share);
                double r = radius * (1 + .036 * Math.sin(t * 5 + bend) + .012 * (random.nextDouble() - .5));
                double x = Math.sin(angle) * r, z = Math.cos(angle) * r;
                double width = Math.min(.071, radius * .036) * (line == 1 ? 1.24 : .86)
                        * (1 + random.nextDouble() * .32) * Math.sin(t * Math.PI);
                if (i > 0) { result.add(new ZoneShapes.Crack(lastX, lastZ, x, z, lastWidth, width, share)); }
                lastX = x;
                lastZ = z;
                lastWidth = width;
            }
        }
        return result;
    }

    static void paint(Drape floor, CombatCue cue, int clock, float partial) {
        float left = cue.scar(clock, partial);
        if (left <= 0) { return; }
        float age = cue.age(clock, partial);
        double head = SweepBlade.arc(age + SweepBlade.LEAD);
        var colors = CombatPalette.embers(cue);
        float flash = FxSettings.flash();
        float burn = left * (.35F + .65F * flash) * CombatCue.alight(age);
        boolean plain = FxSettings.quality() == FxSettings.LIGHT;
        for (var arc : cue.cracks()) {
            float trail = (float) Mth.clamp((head - arc.from()) * 12 + 1, 0, 1);
            if (trail <= 0) { continue; }
            double x = arc.side(), z = arc.along(), u = arc.toSide(), v = arc.toAlong();
            double a = arc.width() / Math.hypot(x, z), b = arc.toWidth() / Math.hypot(u, v);
            float hot = burn * trail * (float) Math.exp(-Math.max(0, head - arc.from()) * 1.15);
            floor.tint(CUT, .82F * trail * left);
            band(floor, x, z, u, v, a, b, -1, 1, 1, 1);
            floor.tint(LIP, .58F * trail * left);
            band(floor, x, z, u, v, a, b, 1, 1.8, 1, 0);
            if (hot > .01F) {
                floor.tint(colors.hot(), hot);
                band(floor, x, z, u, v, a, b, -.7, 1, .85, 1);
                if (!plain) {
                    band(floor, x, z, u, v, a, b, 1, 3, .52, 0);
                    floor.tint(GLINT, hot * flash);
                    band(floor, x, z, u, v, a, b, .12, .62, .92, .92);
                }
            }
        }
    }

    private static void band(Drape floor, double x, double z, double u, double v, double a, double b,
                             double inner, double outer, double startAlpha, double endAlpha) {
        double ai = 1 + a * inner, ao = 1 + a * outer, bi = 1 + b * inner, bo = 1 + b * outer;
        floor.quad(x * ai, z * ai, startAlpha, u * bi, v * bi, startAlpha,
                u * bo, v * bo, endAlpha, x * ao, z * ao, endAlpha);
    }
}
