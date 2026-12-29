package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.util.Mth;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;

/** The local sword crosses a dungeon enemy a little after the damage packet. Follow its actual contact pose. */
public final class SwordContact {
    private record Cut(Vec3 center, Vec3 way, float age) {}
    private static final Map<Integer, Cut> cuts = new LinkedHashMap<>();
    private static WeakReference<Particle> sweep;
    private static WeakReference<net.minecraft.world.entity.player.Player> owner;
    private static int tick;

    private SwordContact() {}

    /** The packet has no owner. Keep the vanilla arc unless both the launch and a direct hit match. */
    public static void remember(Particle particle, double x, double y, double z) {
        var me = Minecraft.getInstance().player;
        if (me == null || me.isSpectator() || !me.isAlive() || me.getMainHandItem().getItem().getClass() != SwordItem.class) { return; }
        float yaw = me.getYRot() * Mth.DEG_TO_RAD;
        if (Math.abs(x - me.getX() + Mth.sin(yaw)) > .002 || Math.abs(z - me.getZ() - Mth.cos(yaw)) > .002
                || Math.abs(y - me.getY(.5)) > .002) { return; }
        for (var other : me.level().players()) {
            if (other != me && !other.isSpectator() && other.distanceToSqr(x, y, z) < 3) { return; }
        }
        sweep = new WeakReference<>(particle);
        tick = me.tickCount;
        owner = new WeakReference<>(me);
    }

    public static void show(DungeonEnemy enemy, float age, float partial, float side) {
        var me = Minecraft.getInstance().player;
        if (me == null || enemy.level() != me.level()) { return; }
        if (sweep != null && age <= 1 && me.getMainHandItem().getItem().getClass() == SwordItem.class && owner.get() == me && me.tickCount >= tick && me.tickCount - tick <= 2) {
            Particle arc = sweep.get();
            if (arc != null && arc.isAlive()) {
                arc.scale(0);
                arc.remove();
            }
            sweep = null;
        }
        if (age < 0 || age > 4 || cuts.size() >= 6) { return; }
        Vec3 center = enemy.getPosition(partial).add(0, enemy.getBbHeight() * .57, 0);
        CounterReach.strike(me, enemy, age, center);
        Vec3 inward = me.getEyePosition(partial).subtract(center).multiply(1, 0, 1).normalize();
        Vec3 direction = new Vec3(-inward.z * side, -.65, inward.x * side).normalize();
        cuts.put(enemy.getId(), new Cut(center.add(inward.scale(enemy.getBbWidth() * .66)), direction, age));
    }

    // Shadow passes and interrupted renders must not carry an old contact into the next frame.
    static void beginFrame() { cuts.clear(); CounterReach.beginFrame(); }

    static boolean pending() { return !cuts.isEmpty() || CounterReach.pending(); }

    static void paint(LightBrush brush, Vec3 camera) {
        if (!pending()) { return; }
        CounterReach.paint(brush, camera);
        float flash = FxSettings.flash();
        for (var entry : cuts.entrySet()) {
            Cut cut = entry.getValue();
            Vec3 at = cut.center.subtract(camera);
            if (at.lengthSqr() < .25) { continue; }
            at = at.scale(1 - .24 / at.length());
            float life = 1 - Mth.clamp(cut.age / 4, 0, 1);
            float travel = 1 - life * life;
            Vec3 exit = at.add(cut.way.scale(.32 * travel));
            brush.with(LightBrush.STREAK, entry.getKey()).streak(exit.subtract(cut.way.scale(.67 - .28 * travel)), exit.add(cut.way.scale(.43)),
                    .012, .044 * life, CombatPalette.INTERRUPT.hot(), 0, (.36F + .46F * flash) * life, 0);
            HitStar.paint(brush, CombatPalette.INTERRUPT, at, cut.way, .55, .6, cut.age, .70F,
                    (.38F + .62F * flash) * life, entry.getKey());
        }
        cuts.clear();
    }
}
