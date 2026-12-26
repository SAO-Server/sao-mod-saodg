package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.platform.forge.network.CombatEffect;

import java.util.ArrayList;
import java.util.List;

/** One cue on the client's own clock. All motion is a function of age, so nothing depends on frame rate. */
final class CombatCue {
    /** Order matches the mode constants in combat_zone.fsh; FADE redraws a stopped windup while it dims. */
    enum Mode { WINDUP, IMPACT, DASH, BREAK, ARRIVAL, SHOCKWAVE, FADE, /** Stands at a shield and leaves the floor alone. */ BLOCK }
    private static final int FADE_TICKS = 7, FADE_IN_TICKS = 3, DASH_TAIL_TICKS = 3;

    final GroundPatches ground;
    final int seed;
    CombatEffect effect;
    Mode mode;
    private int start;
    private int length;
    private float stoppedAt;
    /** Runs a windup until its outcome arrives. */
    private WindupClock sweep;
    /** Whether this windup was let go only because nothing more was heard of it. */
    private boolean unheard;
    /** Whether this blow was stopped by this player's own guard. */
    boolean mine;
    /** How much longer than usual the struck floor holds its heat. */
    float lasting = 1;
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
    /** Clearance over raised floor on the outer edge of a descending cleave. */
    SweepBlade.Paving paving;
    /** Present only during a landed Sentinel cleave, shared by the light and stone passes. */
    CleaveTrace cleave;
    /** World position sampled during the current entity pass. Consumed once by the light pass. */
    net.minecraft.world.phys.Vec3 wrist;
    /** Where the guard of a stopped blow was seen when it was first drawn. */
    net.minecraft.world.phys.Vec3 guard;
    /** Where this blow was seen to land from inside the player's own view, measured from the eye, null for everyone else. */
    net.minecraft.world.phys.Vec3 felt;
    /** Everybody else this blow landed on, a charge keeps its own list. */
    final List<HitStar.Wound> wounds = new ArrayList<>();
    /** Whom a charge ran into, and how it passed this player. */
    final List<ChargeRun.Hit> hits = new ArrayList<>();
    ChargeRun.Miss miss;
    private List<double[]> rim;
    private List<ZoneShapes.Cell> cells;
    private List<ZoneShapes.Wall> walls;
    private List<ZoneShapes.Crack> cracks;
    private List<List<double[]>> bolts;

    CombatCue(CombatEffect effect, GroundPatches ground, int clock) {
        this.effect = effect; this.ground = ground; seed = effect.id() * 0x9E3779B9;
        apply(effect, clock);
    }
    /** Applies the first cue, a repeated one that tells how fast the server runs, or its outcome. */
    void apply(CombatEffect next, int clock) {
        if (next.kind() == CombatEffect.Kind.WINDUP) {
            if (mode == Mode.WINDUP) { sweep.hear(clock, next.elapsed()); return; }
            // Called off here, for example because the attacker is out of sight. After a long silence the attack is real and shown again.
            if (mode == Mode.FADE && !unheard) { return; }
        }
        if (next.kind() == CombatEffect.Kind.FADE) { stop(clock); return; }
        effect = next; start = clock - next.elapsed();
        if (boss() && mode != Mode.IMPACT && next.kind() == CombatEffect.Kind.IMPACT
                && effect.zone().shape() == AttackZone.Shape.CONE && ground != null) {
            paving = SweepBlade.Paving.trace(effect, ground::height);
        }
        cleave = next.kind() == CombatEffect.Kind.IMPACT && next.duration() == 0 && boss()
                && next.zone().shape() == AttackZone.Shape.CONE ? new CleaveTrace(next.zone(), seed) : null;
        switch (next.kind()) {
            case WINDUP -> { set(Mode.WINDUP, Math.max(1, next.duration())); sweep = new WindupClock(clock, next.elapsed(), length); unheard = false; }
            case IMPACT -> { if (next.duration() > 0) { set(Mode.DASH, next.duration()); scar = next.duration() + Math.round(scarTicks(next.zone().shape()) * lasting); } else { set(Mode.IMPACT, boss() ? 18 : 12); scar = Math.round(scarTicks(next.zone().shape()) * lasting); } }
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
    /** Let the blade cross first. Fractures start dark, then the floor catches the light. */
    float floorLight(float age) {
        if (mode != Mode.IMPACT || effect.zone().shape() != AttackZone.Shape.CONE) { return 1; }
        float t = Math.min(1, Math.max(0, age / 1.55F));
        return .32F + .68F * t * t * (3 - 2 * t);
    }

    /** The vanguard's level swing leaves narrow furrows, the sentinel's descending edge splits stone. */
    boolean swept() {
        return mode == Mode.IMPACT && effect.style() == CombatEffect.Style.HEAVY
                && effect.zone().shape() == AttackZone.Shape.CONE;
    }
    /** These blows leave the path of the blade in the stone instead of a filled sector. */
    boolean bladeTrace() { return swept() || cleave != null; }

    boolean boss() { return effect.style() == CombatEffect.Style.BOSS; }
    boolean interruptible() { return effect.style() == CombatEffect.Style.INTERRUPTIBLE; }
    /** The end of a boss, as opposed to one of its attacks. */
    boolean victory() { return boss() && effect.kind() == CombatEffect.Kind.DEFEAT; }
    /** Something that is only announced: its ring on the floor is a hairline nobody can take for an attack. */
    boolean calm() { return mode == Mode.ARRIVAL && effect.style() != CombatEffect.Style.NORMAL || mode == Mode.SHOCKWAVE && !victory(); }
    void stop(int clock) {
        if (mode == Mode.FADE || mode == Mode.IMPACT || mode == Mode.BREAK || mode == Mode.BLOCK) { return; }
        stoppedAt = progress(clock, 0); start = clock; set(Mode.FADE, FADE_TICKS);
    }
    /** Whether this windup lands within the given ticks of this client. */
    boolean due(int clock, int ticks) { return mode == Mode.WINDUP && sweep.due(clock, ticks); }
    /** A windup stays full until its outcome arrives. It only lets go when the server has fallen silent, so nothing stays forever. */
    void expire(int clock) { if (mode == Mode.WINDUP && sweep.silent(clock)) { stop(clock); unheard = true; } }
    boolean finished(int clock) {
        if (mode == Mode.WINDUP || clock - start < Math.max(length, scar) + (mode == Mode.DASH ? DASH_TAIL_TICKS : 0)) { return false; }
        dust.removeIf(puff -> puff.over(clock)); return dust.isEmpty();
    }
    /** Ticks since this mode began. For a windup these are the server's, which can be longer than this client's. */
    float age(int clock, float partial) { return mode == Mode.WINDUP ? sweep.elapsed(clock, partial) : Math.max(0, clock - start + partial); }

    float progress(int clock, float partial) {
        if (mode == Mode.FADE) { return stoppedAt; }
        float value = age(clock, partial) / length;
        return mode == Mode.DASH ? value : Math.min(1, value);
    }
    float opacity(int clock, float partial) {
        float age = age(clock, partial);
        return switch (mode) {
            // The first windup heard of can be a repeated one; elapsed time then already covers the fade in.
            case WINDUP -> Math.min(1, age / FADE_IN_TICKS);
            case FADE -> Math.max(0, 1 - age / length);
            case DASH -> Math.max(0, Math.min(1, (length + DASH_TAIL_TICKS - age) / DASH_TAIL_TICKS));
            default -> 1;
        };
    }
    /** How much of the broken floor is left, 1 to 0. It holds for the first half, then sinks back. */
    float scar(int clock, float partial) { return scar == 0 ? 0 : Math.max(0, Math.min(1, 2 - 2 * age(clock, partial) / scar)); }
    /**
     * The colour of a warning lives for the first two ticks of its blow and is gone right after, 1 to 0: the floor is safe
     * again and has to look it. What stays to show where it struck is broken floor, darker than any warning.
     */
    static float alight(double since) { double t = Math.max(0, Math.min(1, (since - 1.7) / .8)); return (float) (1 - t * t * (3 - 2 * t)); }
    /** Ticks this blow needs to run down its lane; none for one that strikes everywhere at once. */
    int run() { return mode == Mode.DASH ? length : 0; }
    int length() { return length; }
    /**
     * Share of the lane a charge has covered. It follows the body as it is drawn, which trails the server's clock by the time
     * a client needs to move it, and never turns back. Without a body in sight the clock has to do.
     */
    float travelled(double along, int clock, float partial) {
        if (Double.isNaN(along)) { return Math.min(1, Math.max((float) (front / effect.zone().extent()), (float) SentinelCharge.covered(progress(clock, partial)))); }
        front = Math.max(front, Math.min(effect.zone().extent(), along)); return (float) (front / effect.zone().extent());
    }

    List<double[]> rim() { return rim == null ? rim = ZoneShapes.rim(effect.zone()) : rim; }
    List<ZoneShapes.Cell> cells() { return cells == null ? cells = ZoneShapes.cells(effect.zone(), ZonePainter.CELL, seed) : cells; }
    List<ZoneShapes.Wall> walls() { return walls == null ? walls = ZoneShapes.walls(effect.zone(), ZonePainter.CELL) : walls; }
    /** A discharge breaks no stone: it burns the seams it ran through. */
    List<ZoneShapes.Crack> cracks() {
        if (cracks == null) {
            if (swept()) { cracks = SweepTrace.grooves(effect.zone(), seed); }
            else { cracks = interruptible() ? ZoneShapes.seams(effect.zone(), bolts()) : ZoneShapes.cracks(effect.zone(), seed); }
        }
        return cracks;
    }
    List<List<double[]>> bolts() { return bolts == null ? bolts = ZoneShapes.bolts(effect.zone(), walls(), 9, seed) : bolts; }
    /** Ticks until a charge lets go, negative once it runs and NaN for everything else. It digs in for a moment after the warning has ended. */
    float running(int clock, float partial) {
        if (!boss() || effect.zone().shape() != AttackZone.Shape.LANE) { return Float.NaN; } float age = age(clock, partial);
        return mode == Mode.WINDUP ? Math.max(0, length - age) + ChargeRun.DIG : mode == Mode.DASH ? ChargeRun.DIG - age : Float.NaN;
    }
}
