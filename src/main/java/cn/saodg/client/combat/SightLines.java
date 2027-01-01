package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Keeps living enemies in sight. The dust and fire of a blow may hide them for its first ticks, that is its force; after that
 * whatever hangs between them and the camera thins out, because the next attack is read from their bodies.
 */
final class SightLines {
    /** Left of one cloud. Four or five of them usually hang behind each other, and two fifths of such a wall remain. */
    static final float LEFT = .16F;
    private static final double RANGE = 28;
    private static List<LightBrush.Body> bodies = List.of();

    static void update(Minecraft client, Vec3 camera, Collection<CombatCue> cues, int clock, float partial) {
        List<LightBrush.Body> found = new ArrayList<>();
        for (var entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof Enemy) || !(entity instanceof LivingEntity living) || !living.isAlive() || living.isInvisible() || living.distanceToSqr(camera) > RANGE * RANGE) { continue; }
            float open = 1; for (var cue : cues) { if (cue.mode == CombatCue.Mode.IMPACT && living.position().distanceTo(cue.effect.origin()) < cue.effect.zone().extent() + 4) { open = Math.min(open, open(cue.age(clock, partial))); } }
            if (open > .02F) { found.add(new LightBrush.Body(living.getPosition(partial).add(0, living.getBbHeight() * .5, 0).subtract(camera), (living.getBbWidth() * .5 + .25) * open, (living.getBbHeight() * .5 + .15) * open)); }
        }
        found.sort(Comparator.comparingDouble(body -> body.middle().lengthSqr())); bodies = found.size() > LightBrush.BODIES ? found.subList(0, LightBrush.BODIES) : found;
    }
    static List<LightBrush.Body> bodies() { return bodies; }
    static void clear() { bodies = List.of(); }
    /** 0 while a blow is still landing, 1 from its fifth tick. */
    static float open(float age) { return Mth.clamp((age - 2.6F) / 2, 0, 1); }
    /** What is left of a cloud at a place relative to the camera. combat_light.fsh does the same for every pixel. */
    static float left(Vec3 at, List<LightBrush.Body> bodies) {
        double far = at.length(), hidden = 0; if (far < .01) { return 1; } var way = at.scale(1 / far);
        for (var body : bodies) {
            double along = body.middle().dot(way); var off = body.middle().subtract(way.scale(along)); double size = Math.hypot(Math.hypot(off.x, off.z) / body.wide(), off.y / body.tall());
            hidden = Math.max(hidden, (1 - smooth((size - .85) / .70)) * smooth((along - far + body.wide() * .3) / .7));
        }
        return (float) (1 - (1 - LEFT) * hidden);
    }
    private static double smooth(double t) { t = Mth.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
    private SightLines() {}
}
