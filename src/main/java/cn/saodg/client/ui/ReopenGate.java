package cn.saodg.client.ui;

/**
 * 再开一次 on the result's chest. With 跳过动画 off it is the 1 s long press ({@link HoldToOpen}); with it on, a single click
 * opens a small confirm (开启 / 取消) and only 开启 lets the request go. Pure state: {@link #update} (a completed hold) and
 * {@link #confirm} (开启) are the only two moments the screen sends anything, each at most once per press / confirm.
 */
public final class ReopenGate {
    private final HoldToOpen hold = new HoldToOpen();
    private boolean confirming;

    /** Mouse down on the chest. {@code quick}: 跳过动画 is on, so the click opens the confirm instead of starting a hold. */
    public void press(long now, boolean quick) {
        if (confirming) { return; }
        if (quick) { hold.cancel(); confirming = true; } else { hold.press(now); }
    }
    public void release(long now) { hold.release(now); }
    /** Every frame: true once, the frame a full hold completes (跳过动画 off). */
    public boolean update(long now) { return hold.update(now); }
    /** The ring's fill: linear with the hold, so its last segment lights exactly at 1000 ms. */
    public float progress(long now) { return hold.charge(now); }
    public boolean confirming() { return confirming; }
    /** 开启 (or Enter): true once if the confirm was open; the caller sends the request then. */
    public boolean confirm() { if (!confirming) { return false; } confirming = false; return true; }
    /** 取消, Esc or a click away: closes the confirm (and drops any hold), sends nothing. */
    public void cancel() { confirming = false; hold.cancel(); }
}
