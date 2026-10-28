package cn.saodg.domain.encounter;

/** Finite contiguous server ticks. A missed tick cancels rather than replaying old movement or hits. */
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
    public Step advance(long now) {
        double from = distance * completed / ticks;
        if (cancelled) { return new Step(Outcome.CANCELLED, from, from); }
        if (completed == ticks || now < next) { return new Step(Outcome.NONE, from, from); }
        if (now != next) { cancelled = true; return new Step(Outcome.CANCELLED, from, from); }
        completed++; next++;
        return new Step(completed == ticks ? Outcome.FINISHED : Outcome.MOVED, from, distance * completed / ticks);
    }
    public void cancel() { cancelled = true; }
}
