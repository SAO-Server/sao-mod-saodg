package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;

/**
 * A blow that landed on someone else: one small star with hard edges on the body that was struck, white inside and in the colour
 * of the attack at its rim, and a spray of thin lines on the one side the blow leaves by. It is there in full at once, holds, and
 * then dies by getting thinner, not paler. Whoever is hit never sees one from inside: in front of the attacker it would look like a
 * blow of their own that landed. They get {@link HurtEdge}.
 */
final class HitStar {
    /** Someone who was hit. @param way where the blow throws them */
    record Wound(int id, Vec3 at, Vec3 way, int clock) {}

    /** Ticks at full width, and ticks it takes to narrow to nothing afterwards. */
    static final float HOLD = 1.5F, THIN = 3.2F;
    private static final Vector3f CORE = new Vector3f(1, .984F, .925F);
    /** From the outside in: share of the length, share of the width. */
    private static final double[] LONG = {1, .90, .76}, WIDE = {1, .68, .38};

    static float thin(float age, float hold) { return age <= hold ? 1 : (float) Math.pow(Mth.clamp(1 - (age - hold) / THIN, 0, 1), 1.5); }

    /**
     * @param colors of the attack that struck
     * @param at seen from the camera
     * @param way where the blow goes on to; only the part of it that shows in the picture counts
     * @param size length of the longest ray in blocks
     * @param weight 0 for a light blow, 1 for the heaviest: more rays, more lines
     */
    static void paint(LightBrush brush, CombatPalette colors, Vec3 at, Vec3 way, double size, double weight, float age, float hold, float strength, int seed) {
        float thin = thin(age, hold); if (age < 0 || thin <= .02F || at.lengthSqr() < .01) { return; }
        var look = at.normalize(); var flat = way.subtract(look.scale(way.dot(look)));
        // A blow straight at the eye has no direction in the picture. It goes down and to one side.
        if (flat.lengthSqr() < .02) { flat = LightBrush.level(at).scale(.55).add(0, -.83, 0); }
        flat = flat.normalize(); var side = look.cross(flat).normalize(); var random = new Random(seed * 31L + 170);
        int small = FxSettings.pieces(6) + (int) Math.round(3 * weight), lines = Math.max(4, FxSettings.pieces(8)) + (int) Math.round(3 * weight), all = 4 + small + lines;
        double open = .82 + .18 * Math.min(1, age / .5) + .10 * (1 - thin), root = size * Mth.lerp(weight, .065, .085) * thin, run = 1 - Math.pow(1 - Math.min(1, age / (hold + 1.9)), 2);
        var from = new Vec3[all]; var to = new Vec3[all]; var wide = new double[all];
        for (int i = 0; i < 4 + small; i++) {
            Vec3 ray; double reach;
            if (i < 4) {
                ray = (i < 2 ? flat : side).scale(i % 2 == 0 ? 1 : -1).add((i < 2 ? side : flat).scale((random.nextDouble() - .5) * .16)).normalize();
                reach = size * switch (i) { case 0 -> 1; case 1 -> .76; case 2 -> .60; default -> .50; }; wide[i] = root * (i < 2 ? 1 : .8);
            } else {
                double turn = random.nextDouble() * Math.PI * 2; ray = flat.scale(Math.cos(turn)).add(side.scale(Math.sin(turn))); reach = size * (.18 + .24 * random.nextDouble()); wide[i] = root * (.45 + .3 * random.nextDouble());
            }
            from[i] = at; to[i] = at.add(ray.scale(reach * open));
        }
        for (int i = 4 + small; i < all; i++) {
            double fan = (random.nextDouble() - .5) * 1.25, far = size * (.75 + .95 * random.nextDouble()); var ray = flat.scale(Math.cos(fan)).add(side.scale(Math.sin(fan)));
            from[i] = at.add(ray.scale(far * .74 * run)); to[i] = at.add(ray.scale(far * (.42 + .68 * run))); wide[i] = size * (.011 + .010 * random.nextDouble()) * thin;
        }
        // Layer by layer, so that no ray covers the white inside of another one.
        Vector3f[] heat = {colors.tint(), colors.hot(), CORE}; for (int layer = 0; layer < heat.length; layer++) { for (int i = 0; i < all; i++) { brush.spike(from[i], from[i].lerp(to[i], LONG[layer]), wide[i] * WIDE[layer], heat[layer], strength); } }
    }
    private HitStar() {}
}
