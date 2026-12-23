package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * One cloud of floor dust. Where it is and how much is left follow from its age alone, so it moves the same at any frame rate:
 * thrown hard, braked by the air within half a second, then it swells, drifts and is eaten away from its edges.
 */
record BlastDust(Vec3 at, Vec3 thrown, double floor, float size, float peak, float born, int life, int seed, Vector3f color, float warm) {
    private static final double DRAG = .17;
    private static final Vector3f FIRE = new Vector3f(1, .52F, .20F);

    boolean over(float clock) { return clock - born >= life; }
    /** Distance covered after some ticks per block-per-tick of initial speed. */
    static double travelled(double age) { return (1 - Math.exp(-DRAG * age)) / DRAG; }
    Vec3 position(double age) { double far = travelled(Math.max(0, age)); return at.add(thrown.x * far, thrown.y * far + .004 * age, thrown.z * far); }
    float radius(double age) { return size * (float) (.42 + .78 * (1 - Math.exp(-.22 * Math.max(0, age)))); }
    /** Full within two ticks, then thinning ever more slowly, never in step with its neighbours. */
    float left(double age) { float t = (float) (age / life); return t <= 0 || t >= 1 ? 0 : peak * Math.min(1, (float) age / 1.6F) * (float) Math.pow(1 - t, 1.15); }

    void paint(LightBrush brush, Vec3 camera, float clock, float brightness, float flash) {
        double age = clock - born; float left = left(age); if (left <= .01F) { return; }
        float lit = brightness, glow = warm * flash * (float) Math.exp(-age * .32);
        // Nobody should fight blind: clouds thin out right in front of the eyes.
        left *= veil(position(age).distanceTo(camera)); if (left <= .01F) { return; }
        var shown = new Vector3f(color.x * lit + FIRE.x * glow, color.y * lit + FIRE.y * glow, color.z * lit + FIRE.z * glow);
        brush.with(LightBrush.DUST, seed).puff(position(age).subtract(camera), floor - camera.y, radius(age), shown, left);
    }
    static float veil(double distance) { return (float) Mth.clamp((distance - .8) / 4, 0, 1); }
    /** Halfway from the floor's map colour to a warm grey: the pure colour looks like paint, plain grey like steam. */
    static Vector3f tint(int stone, float shade) {
        return new Vector3f(shade * (.44F + .46F * (stone >> 16 & 255) / 255F), shade * (.41F + .46F * (stone >> 8 & 255) / 255F), shade * (.37F + .46F * (stone & 255) / 255F));
    }
    static float brightness(int block, int sky, float day) { return Mth.clamp(.18F + .82F * Math.max((float) Math.pow(block / 15F, 1.2), sky / 15F * day), 0, 1); }
}
