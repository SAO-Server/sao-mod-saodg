package cn.saodg.client.ui;

/**
 * 长按宝箱开启: holding the lifted chest (or 长按再开一次 on the result) for {@link #HOLD} ms is the confirmation; the hold is the charge. The ring fills eased fast-then-slow;
 * letting go early rewinds it quickly and sends nothing. Pure state, driven by the screen's clock; {@link #update}
 * reports true exactly once, when the hold completes, and that is the only moment the claim is sent.
 */
public final class HoldToOpen {
    public static final int HOLD = 1000, REWIND = 180;
    private boolean held, fired;
    private long since = -1;
    /** Raw fill 0..1 at the last change, and when it changed. */
    private float base, baseRaw; private long at = -1;

    /** Mouse down or Enter/Space down on the button. Key repeats are ignored. */
    public void press(long now) {
        if (held) { return; }
        float shown = raw(now); at = now; held = true; fired = false;
        since = now - Math.round((1 - (float) Math.cbrt(1 - shown)) * HOLD); // pick up a rewinding ring where it stands
    }
    /** Mouse up or key up: an early release rewinds and sends nothing. */
    public void release(long now) { if (!held) { return; } baseRaw = raw(now); base = progress(now); at = now; held = false; }
    /** Call every frame; true once, the frame the hold completes. */
    public boolean update(long now) {
        if (held && !fired && now - since >= HOLD) { fired = true; held = false; base = baseRaw = 0; at = now; return true; }
        return false;
    }
    /** Cancels without sending (the button became disabled, the screen changed). */
    public void cancel() { held = false; base = baseRaw = 0; at = -1; }
    public boolean holding() { return held; }

    float raw(long now) {
        if (at < 0) { return 0; }
        if (held) { return Math.min(1, (now - since) / (float) HOLD); }
        return Math.max(0, base - (now - at) / (float) REWIND);
    }
    /** Linear 0..1 (holding or rewinding): what drives the charge visuals, so a full hold is exactly {@link #HOLD} ms of charge. */
    public float charge(long now) {
        if (held || at < 0 || base <= 0) { return held ? raw(now) : 0; }
        return baseRaw * Math.max(0, 1 - (now - at) / (REWIND * base)); // rewinds with the ring, so both reach zero together
    }
    /** What the ring shows: eased fast-then-slow while holding, a quick linear rewind after a release. */
    public float progress(long now) { float r = raw(now); return held ? RewardChestPaint.ease(r) : r; }
}
