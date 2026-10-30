package cn.saodg.client.ui;

/**
 * The clock an opening plays on, and 跳过动画 ticked while it plays: "跳过动画 immediately does the flash". From the tick on,
 * the rest runs on the quick clock from exactly where it stands: never backwards, nothing cut. A staged opening ticked before
 * the flash is already inside its lead-in to the white-out, so the flash comes at once; after the flash, the remaining items
 * and chips play at quick speed. Unticking changes nothing for the opening in progress. Purely visual: it sends nothing.
 */
public final class OpeningClock {
    private RewardOpening.Spec spec;
    /** Effective time = real time since the grant + offset (0 until a skip). */
    private long offset, skippedAt = -1;
    /** Balance count-up progress at the skip (count runs 700 ms from the summary chips). */
    private float countAt;
    public static final float COUNT = 700;

    public OpeningClock(RewardOpening.Spec spec) { this.spec = spec; }
    /** The spec to paint with (the quick one after a skip). */
    public RewardOpening.Spec spec() { return spec; }
    /** Real time since the grant → the time to hand {@link RewardOpening#paint} and friends with {@link #spec}. */
    public long time(long since) { return since + offset; }
    public long end() { return RewardOpening.end(spec); }

    /** 跳过动画 ticked at {@code since}: carry on at quick speed from the current beat. False when nothing changes. */
    public boolean skip(long since) {
        if (spec.quick() || spec.reduced()) { return false; }
        long t = time(since); if (t >= end()) { return false; }
        long q = RewardOpening.quickTime(spec, t); var quick = spec.quick(true);
        long r = Math.max(0, RewardOpening.real(quick, q));
        while (RewardOpening.quickTime(quick, r) < q) { r++; } // never a beat backwards
        countAt = count(since); skippedAt = since; spec = quick; offset = r - since; return true;
    }
    public boolean skipped() { return skippedAt >= 0; }

    /** Balance chips' count-up progress 0..1 (unclamped above): 700 ms from the summary chips, never stepping back on a skip. */
    public float count(long since) {
        if (spec.reduced()) { return 1; }
        float now = (time(since) - RewardOpening.summaryAtReal(spec)) / COUNT;
        if (skippedAt >= 0 && countAt > 0) { return countAt + (since - skippedAt) / COUNT; }
        return now;
    }
}
