package cn.saodg.domain.encounter;

/**
 * Finite contiguous server ticks. A missed tick cancels rather than replaying old movement or hits. The body gathers speed
 * over the first half and keeps it from there, so it can be seen coming; when it arrives and how far it gets do not depend on that.
 */
public final class SentinelCharge {
    public enum Outcome { NONE, MOVED, FINISHED, CANCELLED }
    public record Step(Outcome outcome, double from, double to) {}
    private final int ticks;
    private final double distance;
    private long next;
    private int completed;
    private boolean cancelled;
    public SentinelCharge(long start, int ticks, double distance) {
        if (start < 0 || ticks < 6 || ticks > 40 || start > Long.MAX_VALUE - ticks || !Double.isFinite(distance)
                || distance <= 0 || distance > 24 || distance > ticks) { throw new IllegalArgumentException("invalid sentinel charge"); }
        this.ticks = ticks; this.distance = distance; next = start;
    }
    /** Speed on the even second half, in shares of the way per share of the time. No charge is shorter in ticks than in blocks, so this is also the longest step in one tick. */
    public static final double RUN = 4 / 3D;
    /** Share of the way covered after a share of the time: about a seventh in the first third, all of it at the end. */
    public static double covered(double time) {
        time = Math.max(0, Math.min(1, time)); return time >= 1 ? 1 : time < .5 ? RUN * time * time : RUN * (time - .25);
    }
    /** The other way round: when a place this far along the way is reached. */
    public static double reached(double way) {
        way = Math.max(0, Math.min(1, way)); return way < RUN * .25 ? Math.sqrt(way / RUN) : way / RUN + .25;
    }
    private double at(int tick) { return tick == ticks ? distance : distance * covered(tick / (double) ticks); }
    public Step advance(long now) {
        double from = at(completed);
        if (cancelled) { return new Step(Outcome.CANCELLED, from, from); }
        if (completed == ticks || now < next) { return new Step(Outcome.NONE, from, from); }
        if (now != next) { cancelled = true; return new Step(Outcome.CANCELLED, from, from); }
        completed++; next++;
        return new Step(completed == ticks ? Outcome.FINISHED : Outcome.MOVED, from, at(completed));
    }
    public void cancel() { cancelled = true; }
}
