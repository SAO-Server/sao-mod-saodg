package cn.saodg.client.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * One cloud of floor dust. Where it is and how much is left follow from its age alone, so it moves the same at any frame rate:
 * thrown hard, braked by the air within half a second, then it swells, drifts and is eaten away from its edges.
 */
record BlastDust(Vec3 at, Vec3 thrown, double floor, float size, float peak, float born, int life, int seed, Vector3f color, float warm) {
    private static final double DRAG = .17;
    /** Whatever draws one cloud, given relative to the camera. */
    interface Cloud { void puff(Vec3 at, double floor, double radius, Vector3f color, float alpha, int seed); }

    boolean over(float clock) { return clock - born >= life; }
    /** Distance covered after some ticks per block-per-tick of initial speed. */
    static double travelled(double age) { return (1 - Math.exp(-DRAG * age)) / DRAG; }
    Vec3 position(double age) { double far = travelled(Math.max(0, age)); return at.add(thrown.x * far, thrown.y * far + .004 * age, thrown.z * far); }
    float radius(double age) { return size * (float) (.42 + .78 * (1 - Math.exp(-.22 * Math.max(0, age)))); }
    /** Full within two ticks, then thinning ever more slowly, never in step with its neighbours. */
    float left(double age) { float t = (float) (age / life); return t <= 0 || t >= 1 ? 0 : peak * Math.min(1, (float) age / 1.6F) * (float) Math.pow(1 - t, 1.15); }

    void paint(Cloud out, Vec3 camera, float clock, float brightness, float flash) {
        double age = clock - born; float left = left(age); if (left <= .01F) { return; }
        float glow = warm * flash * (float) Math.exp(-age * .32);
        // Nobody should fight blind: clouds thin out right in front of the eyes.
        left *= veil(position(age).distanceTo(camera)); if (left <= .01F) { return; }
        var shown = shade(color, brightness, glow);
        out.puff(position(age).subtract(camera), floor - camera.y, radius(age), shown, left, seed);
    }
    /** Dust only reflects: the flash of the blow lifts a dark place to twilight and warms it, but adds no light of its own. */
    static Vector3f shade(Vector3f color, float brightness, float glow) {
        float lit = Math.max(brightness, .50F * glow); return new Vector3f(color.x * lit, color.y * lit * (1 - .22F * glow), color.z * lit * (1 - .45F * glow));
    }
    static float veil(double distance) { return (float) Mth.clamp((distance - .8) / 4, 0, 1); }
    /** Halfway from the floor's map colour to a warm grey: the pure colour looks like paint, plain grey like steam. */
    static Vector3f tint(int stone, float shade) {
        return new Vector3f(shade * (.44F + .46F * (stone >> 16 & 255) / 255F), shade * (.41F + .46F * (stone >> 8 & 255) / 255F), shade * (.37F + .46F * (stone & 255) / 255F));
    }
    /** The brightness of the floor the dust comes from, worked out the way the game lights blocks. {@code gamma} is the player's own setting. */
    static float brightness(int block, int sky, float day, float gamma) {
        float lit = Math.min(1, .04F + .96F * Math.max(Math.min(1, 1.4F * curve(block)), curve(sky) * (day * .95F + .05F))), rest = 1 - lit; return Mth.lerp(gamma, lit, 1 - rest * rest * rest * rest);
    }
    private static float curve(int level) { float share = level / 15F; return share / (4 - 3 * share); }
}
