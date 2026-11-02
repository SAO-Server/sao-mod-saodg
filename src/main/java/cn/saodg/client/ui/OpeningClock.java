package cn.saodg.client.ui;

/**
 * The clock an opening plays on, fixed at the grant: 跳过动画 is a mode chosen before the opening (quick or default timing,
 * and with it on 选择 goes straight to the flash). Ticking or unticking it while an opening plays changes nothing on screen;
 * it only applies to the next one. Purely visual: it sends nothing.
 */
public final class OpeningClock {
    private final RewardOpening.Spec spec;
    public static final float COUNT = 700;

    public OpeningClock(RewardOpening.Spec spec) { this.spec = spec; }
    public RewardOpening.Spec spec() { return spec; }
    /** Real time since the grant → the time to hand {@link RewardOpening#paint} and friends. */
    public long time(long since) { return since; }
    public long end() { return RewardOpening.end(spec); }
    /** Balance chips' count-up progress (unclamped): 700 ms from the summary chips. */
    public float count(long since) { return spec.reduced() ? 1 : (since - RewardOpening.summaryAtReal(spec)) / COUNT; }
}
