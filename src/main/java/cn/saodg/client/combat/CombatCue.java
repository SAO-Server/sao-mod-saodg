package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;

import java.util.ArrayList;
import java.util.List;

/** One cue on the client's own clock. All motion is a function of age, so nothing depends on frame rate. */
final class CombatCue {
    /** Order matches the mode constants in combat_zone.fsh; FADE redraws a stopped windup while it dims. */
    enum Mode { WINDUP, IMPACT, DASH, BREAK, ARRIVAL, SHOCKWAVE, FADE, /** Stands at a shield and leaves the floor alone. */ BLOCK }
    private static final int FADE_TICKS = 7, FADE_IN_TICKS = 3, OVERDUE_TICKS = 10, DASH_TAIL_TICKS = 9;

    final GroundPatches ground;
    final int seed;
    CombatEffect effect;
    Mode mode;
    private int start;
    private int length;
    private float stoppedAt;
    /** How far along the lane the charging enemy has been seen. */
    private double front;
    /** Ticks a struck floor stays broken, counted from the blow. */
    private int scar;
    /** Dust this cue has thrown up so far; it may outlast everything else. */
    final List<BlastDust> dust = new ArrayList<>();
    boolean seenEntity;
    /** Where the sign of this warning lies in the attack's frame, chosen when it is first drawn. */
    double[] sign;
    /** Where its swing crosses the player's own view, see {@link BlastLight#passing}; negative until the blow lands. */
    double passing = -1;
    /** Where the guard of a stopped blow was seen when it was first drawn. */
    net.minecraft.world.phys.Vec3 guard;
    private List<double[]> rim;
    private List<ZoneShapes.Cell> cells;
    private List<ZoneShapes.Wall> walls;
    private List<ZoneShapes.Crack> cracks;

    CombatCue(CombatEffect effect, GroundPatches ground, int clock) {
        this.effect = effect; this.ground = ground; seed = effect.id() * 0x9E3779B9;
        apply(effect, clock);
    }
    /** Applies the first cue, a clock correction for the same windup, or its outcome. */
    void apply(CombatEffect next, int clock) {
        if (next.kind() == CombatEffect.Kind.WINDUP && mode == Mode.WINDUP) {
            // Small network jitter is left alone; the sweep must not visibly jump every second.
            if (Math.abs(clock - next.elapsed() - start) > 2) { start = clock - next.elapsed(); }
            return;
        }
        if (next.kind() == CombatEffect.Kind.FADE) { stop(clock); return; }
        effect = next; start = clock - next.elapsed();
        switch (next.kind()) {
            case WINDUP -> set(Mode.WINDUP, Math.max(1, next.duration()));
            case IMPACT -> { if (next.duration() > 0) { set(Mode.DASH, next.duration()); } else { set(Mode.IMPACT, boss() ? 18 : 12); scar = scarTicks(next.zone().shape()); } }
            case BREAK -> set(Mode.BREAK, 15);
            case BLOCK -> set(Mode.BLOCK, boss() ? 22 : 17);
            case SPAWN -> set(Mode.ARRIVAL, Math.max(1, next.duration()));
            default -> set(Mode.SHOCKWAVE, Math.max(1, next.duration()));
        }
    }
    private void set(Mode next, int ticks) { mode = next; length = ticks; scar = 0; }
    private int scarTicks(AttackZone.Shape shape) {
        return switch (shape) { case CIRCLE -> boss() ? 44 : 26; case CONE -> boss() ? 32 : 22; case LANE -> boss() ? 28 : 20; };
    }
    boolean boss() { return effect.style() == CombatEffect.Style.BOSS; }
    boolean interruptible() { return effect.style() == CombatEffect.Style.INTERRUPTIBLE; }
    /** The end of a boss, as opposed to one of its attacks. */
    boolean victory() { return boss() && effect.kind() == CombatEffect.Kind.DEFEAT; }
    /** Something that is only announced: its ring on the floor is a hairline nobody can take for an attack. */
    boolean calm() { return mode == Mode.ARRIVAL && effect.style() != CombatEffect.Style.NORMAL || mode == Mode.SHOCKWAVE && !victory(); }
    void stop(int clock) {
        if (mode == Mode.FADE || mode == Mode.IMPACT || mode == Mode.BREAK || mode == Mode.BLOCK) { return; }
        stoppedAt = Math.min(1, (clock - start) / (float) length); start = clock; set(Mode.FADE, FADE_TICKS);
    }
    /** A windup whose outcome never arrives lets go shortly after it should have landed. */
    void expire(int clock) { if (mode == Mode.WINDUP && clock - start > length + OVERDUE_TICKS) { stop(clock); } }
    boolean finished(int clock) {
        if (mode == Mode.WINDUP || clock - start < Math.max(length, scar) + (mode == Mode.DASH ? DASH_TAIL_TICKS : 0)) { return false; }
        dust.removeIf(puff -> puff.over(clock)); return dust.isEmpty();
    }
    float age(int clock, float partial) { return Math.max(0, clock - start + partial); }

    float progress(int clock, float partial) {
        if (mode == Mode.FADE) { return stoppedAt; }
        float value = age(clock, partial) / length;
        return mode == Mode.DASH ? value : Math.min(1, value);
    }
    float opacity(int clock, float partial) {
        float age = age(clock, partial);
        return switch (mode) {
            // The first resent windup can start late; elapsed time then already covers the fade in.
            case WINDUP -> Math.min(1, age / FADE_IN_TICKS);
            case FADE -> Math.max(0, 1 - age / length);
            case DASH -> Math.max(0, Math.min(1, (length + DASH_TAIL_TICKS - age) / DASH_TAIL_TICKS));
            default -> 1;
        };
    }
    /** How much of the broken floor is left, 1 to 0. It holds for the first half, then sinks back. */
    float scar(int clock, float partial) { return scar == 0 ? 0 : Math.max(0, Math.min(1, 2 - 2 * age(clock, partial) / scar)); }
    int length() { return length; }
    /**
     * Share of the lane a charge has covered. It follows the body as it is drawn, which trails the server's clock by the time
     * a client needs to move it, and never turns back. Without a body in sight the clock has to do.
     */
    float travelled(double along, int clock, float partial) {
        if (Double.isNaN(along)) { return Math.min(1, Math.max((float) (front / effect.zone().extent()), progress(clock, partial))); }
        front = Math.max(front, Math.min(effect.zone().extent(), along)); return (float) (front / effect.zone().extent());
    }

    List<double[]> rim() { return rim == null ? rim = ZoneShapes.rim(effect.zone()) : rim; }
    List<ZoneShapes.Cell> cells() { return cells == null ? cells = ZoneShapes.cells(effect.zone(), ZonePainter.CELL, seed) : cells; }
    List<ZoneShapes.Wall> walls() { return walls == null ? walls = ZoneShapes.walls(effect.zone(), ZonePainter.CELL) : walls; }
    List<ZoneShapes.Crack> cracks() { return cracks == null ? cracks = ZoneShapes.cracks(effect.zone(), seed) : cracks; }
}
