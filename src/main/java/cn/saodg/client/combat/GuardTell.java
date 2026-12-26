package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A small copy of the floor shield beside the attacker's free shoulder when the defender is standing on the sign. */
final class GuardTell {
    private static final Vector3f INK = new Vector3f(.055F, .027F, .033F);
    private static final Vector3f GOLD = new Vector3f(1, .61F, .13F);
    private static final Vector3f CREAM = new Vector3f(1, .96F, .81F);
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private GuardTell() {}

    /** Fade as the floor glyph comes into view, or when the eye moves clear of the cone. */
    static float visibility(CombatEffect effect, Vec3 eye, double pitch) {
        if (effect.answer() != CombatEffect.Answer.BLOCK || effect.zone().shape() != AttackZone.Shape.CONE) { return 0; }
        double[] at = CombatEffectsClient.local(effect, eye);
        double distance = Math.hypot(at[0], at[1]);
        double edge = effect.zone().distance(at[0], at[1]);
        double below = eye.y - effect.origin().y;
        if (distance < .6 || below < 0 || below > 3.5) { return 0; }
        return (float) (Mth.clamp((.45 - edge) * 3, 0, 1) * Mth.clamp((6 - distance) / 1.25, 0, 1)
                * Mth.clamp((38 - pitch) / 13, 0, 1));
    }

    private static Vec3 center(Vec3 from, Vec3 aside) {
        double distance = from.horizontalDistance();
        // Depth tested, on the open side of the swing. The blade itself crosses the other shoulder.
        double lift = Mth.clamp((-from.y) * .80, .92, 1.47);
        // At arm's length the free forearm projects past the shoulder. Leave room for the inner pointer too.
        double clearance = Mth.clamp((3.85 - distance) / 1.45, 0, 1);
        double offset = Math.min(.90, distance * (.245 + .124 * clearance));
        return from.multiply(.89, 1, .89).add(0, lift, 0).add(aside.scale(offset));
    }

    /** Bring the floor shield back as the shoulder passes the edge of the camera. */
    static float inFrame(Vec3 from, Vec3 look, Vec3 left, Vec3 up, double scaleX, double scaleY) {
        var point = center(from, new Vec3(-from.z, 0, from.x).normalize());
        double depth = point.dot(look);
        if (depth <= .1) { return 0; }
        double edge = Math.max(Math.abs(point.dot(left) * scaleX), Math.abs(point.dot(up) * scaleY)) / depth;
        return (float) Mth.clamp((.87 - edge) / .18, 0, 1);
    }

    static void paint(LightBrush brush, CombatEffect effect, Vec3 eye, double pitch, float opacity, float progress) {
        float alpha = opacity * visibility(effect, eye, pitch);
        if (alpha < .02F) { return; }
        Vec3 from = effect.origin().subtract(eye);
        double distance = from.horizontalDistance();
        Vec3 aside = new Vec3(-from.z, 0, from.x).normalize();
        Vec3 center = center(from, aside);
        double radius = Math.min(.245, distance * .062) * (1 + .12 * progress * progress);
        double[] shape = WarningMark.of(effect, from.x, from.z).glyph();
        brush.with(LightBrush.SPIKE, 0);
        for (int layer = 0; layer < 3; layer++) {
            double size = radius * (layer == 0 ? 1.20 : layer == 1 ? 1.08 : .88);
            for (int i = 0; i < shape.length; i += 2) {
                double x = shape[i], y = shape[i + 1];
                // Join the halves of the backing, leaving a dark spine visible through the split.
                if (Math.abs(x) < .1 && layer < 2) { x = layer == 0 ? 0 : Math.copySign(.085, x); }
                Vec3 corner = center.add(aside.scale(x * size)).add(UP.scale(y * size));
                brush.vertex(corner, layer == 0 ? INK : layer == 1 ? GOLD : CREAM, alpha, .1, 0);
            }
        }
        // The two small pointers close on the shield in the last part of the draw.
        double gap = 1.60 - .54 * progress * progress;
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 tip = center.add(aside.scale(sign * gap * radius));
            Vec3 root = tip.add(aside.scale(sign * .54 * radius));
            brush.spike(root, tip, radius * .23, INK, alpha);
            brush.spike(root, tip, radius * .14, CREAM, alpha);
        }
    }
}
