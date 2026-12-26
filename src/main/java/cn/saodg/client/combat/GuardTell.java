package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A small copy of the floor shield beside the attacker's free shoulder when the defender is standing on the sign. */
final class GuardTell {
    private static final Vector3f INK = new Vector3f(.055F, .027F, .033F);
    private static final Vector3f GOLD = new Vector3f(1, .61F, .13F);
    private static final Vector3f CREAM = new Vector3f(1, .96F, .81F);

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

    /** At an oblique angle move a clipped sign above the sword, keeping its depth.
     * If even the attacker has gone out of view, retain the mark on the floor. */
    static Vec3 framed(Vec3 from, Vec3 look, Vec3 left, Vec3 up, double sx, double sy) {
        Vec3 point = center(from, new Vec3(-from.z, 0, from.x).normalize());
        double depth = point.dot(look);
        if (depth <= .1 || sx <= 0 || sy <= 0) { return null; }
        double x = point.dot(left) * sx / depth, y = point.dot(up) * sy / depth;
        double a = Mth.clamp((Math.abs(x) - .43) / .35, 0, 1);
        double u = Mth.clamp(x, -.54, .54);
        double v = Mth.clamp(Mth.lerp(a * a * (3 - 2 * a), y, .39), -.44, .47);
        return point.add(left.scale((u - x) * depth / sx)).add(up.scale((v - y) * depth / sy));
    }

    static float framedShare(Vec3 from, Vec3 look, Vec3 left, Vec3 up, double sx, double sy) {
        if (sx > 2 || sy > 3) { return inFrame(from, look, left, up, sx, sy); }
        Vec3 chest = from.add(0, 1.23, 0);
        double depth = chest.dot(look);
        if (depth <= .1 || framed(from, look, left, up, sx, sy) == null) { return 0; }
        double edge = Math.max(Math.abs(chest.dot(left) * sx), Math.abs(chest.dot(up) * sy)) / depth;
        return (float) Mth.clamp((1.13 - edge) / .18, 0, 1);
    }

    /** The last beat closes around the actual floor glyph without revealing a hidden caster. */
    static void floorBeat(LightBrush brush, CombatCue cue, Vec3 eye, float opacity, float progress) {
        if (progress <= .56 || cue.effect.answer() != CombatEffect.Answer.BLOCK
                || cue.effect.zone().shape() != AttackZone.Shape.CONE) { return; }
        WarningMark mark = CombatEffectsRenderer.mark(cue);
        double beat = Mth.clamp((progress - .56) / .44, 0, 1);
        float alpha = opacity * (float) Math.min(1, beat * 3.2);
        for (int sign = -1; sign <= 1; sign += 2) {
            double gap = sign * (1.86 - .98 * beat * beat);
            Vec3 a = peg(cue, eye, mark.place(gap + sign * .53, 0));
            Vec3 b = peg(cue, eye, mark.place(gap, 0));
            if (a == null || b == null || Math.abs(a.y - b.y) > .08) { continue; }
            brush.spike(a, b, mark.size() * .28, INK, alpha);
            brush.spike(a, b, mark.size() * .14, CREAM, alpha);
        }
    }

    private static Vec3 peg(CombatCue cue, Vec3 eye, double[] local) {
        if (cue.effect.zone().distance(local[0], local[1]) > 0) { return null; }
        Vec3 at = cue.effect.point(local[0], local[1]);
        Vec3 d = at.subtract(cue.effect.origin());
        double y = cue.ground.surface(d.x, d.z);
        return Double.isFinite(y) ? at.subtract(eye).add(0, y + .057, 0) : null;
    }

    static void paint(LightBrush brush, CombatEffect effect, Vec3 eye, Camera camera, float opacity, float progress) {
        double pitch = camera.getXRot();
        float alpha = opacity * visibility(effect, eye, pitch);
        if (alpha < .02F) { return; }
        Vec3 from = effect.origin().subtract(eye);
        Vec3 look = new Vec3(camera.getLookVector()), left = new Vec3(camera.getLeftVector()), up = new Vec3(camera.getUpVector());
        var projection = RenderSystem.getProjectionMatrix();
        double sx = projection.m00(), sy = projection.m11();
        alpha *= framedShare(from, look, left, up, sx, sy);
        if (alpha < .02F) { return; }
        Vec3 center = framed(from, look, left, up, sx, sy);
        if (center == null) { return; }
        Vec3 aside = left.scale(-1);
        double radius = Math.min(Math.min(.245, from.horizontalDistance() * .062), center.dot(look) * .115 / Math.max(sx, sy))
                * (1 + .12 * progress * progress);
        double[] shape = WarningMark.of(effect, from.x, from.z).glyph();
        brush.with(LightBrush.SPIKE, 0);
        for (int layer = 0; layer < 3; layer++) {
            double size = radius * (layer == 0 ? 1.20 : layer == 1 ? 1.08 : .88);
            for (int i = 0; i < shape.length; i += 2) {
                double x = shape[i], y = shape[i + 1];
                // Join the halves of the backing, leaving a dark spine visible through the split.
                if (Math.abs(x) < .1 && layer < 2) { x = layer == 0 ? 0 : Math.copySign(.085, x); }
                Vec3 corner = center.add(aside.scale(x * size)).add(up.scale(y * size));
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
