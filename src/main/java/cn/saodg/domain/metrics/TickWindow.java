package cn.saodg.domain.metrics;

import java.util.Arrays;

/** Fixed-memory timing window. Sorting occurs only when an administrator requests a snapshot. */
public final class TickWindow {
    public record Summary(int samples, double meanMs, double p50Ms, double p95Ms, double p99Ms, double maxMs) {}
    private final long[] values;
    private int cursor, count;
    public TickWindow(int capacity) {
        if (capacity < 1 || capacity > 12000) { throw new IllegalArgumentException("invalid timing capacity"); }
        values = new long[capacity];
    }
    public void add(long nanos) {
        if (nanos < 0) { throw new IllegalArgumentException("negative duration"); }
        values[cursor] = nanos; cursor = (cursor + 1) % values.length; count = Math.min(count + 1, values.length);
    }
    public Summary snapshot() { return summarize(Arrays.copyOf(values, count), false); }
    public static Summary summarize(long[] nanos, boolean ignoreZero) {
        long[] sorted = Arrays.stream(nanos).filter(value -> value >= 0 && (!ignoreZero || value > 0)).sorted().toArray();
        if (sorted.length == 0) { return new Summary(0, 0, 0, 0, 0, 0); }
        return new Summary(sorted.length, Arrays.stream(sorted).average().orElse(0) / 1_000_000D,
                percentile(sorted, .5), percentile(sorted, .95), percentile(sorted, .99), sorted[sorted.length - 1] / 1_000_000D);
    }
    private static double percentile(long[] sorted, double rank) { return sorted[(int) Math.ceil(rank * sorted.length) - 1] / 1_000_000D; }
}
