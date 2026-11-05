package cn.saodg.domain.run;

/** Consecutive server-tick contact; duplicate block callbacks never advance the timer. */
public final class PortalEntryCharge {
    public static final int REQUIRED_TICKS = 60;
    private long started = Long.MIN_VALUE;
    private long lastTouch = Long.MIN_VALUE;

    public record Progress(boolean started, int secondsRemaining, boolean complete, boolean announce) {}

    /** Null means this tick was already processed. A missed tick cancels prior progress. */
    public Progress touch(long tick) {
        if (tick == lastTouch) { return null; }
        boolean fresh = started == Long.MIN_VALUE || tick != lastTouch + 1;
        if (fresh) { started = tick; }
        lastTouch = tick;
        long elapsed = tick - started;
        return new Progress(fresh, (int) Math.max(0, (REQUIRED_TICKS - elapsed + 19) / 20), elapsed >= REQUIRED_TICKS, fresh || elapsed % 20 == 0);
    }

    public boolean expired(long tick) { return lastTouch < tick - 1; }
}
