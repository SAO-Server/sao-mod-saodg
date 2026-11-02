package cn.saodg.client.ui;

/**
 * 选择 → 长按宝箱开启. 选择 (one click) stages the chosen tier: the other cards slide away and the chosen card lifts to the
 * centre and waits; nothing is sent. Holding the lifted chest for {@link HoldToOpen#HOLD} ms plays the charge and is the
 * confirmation: {@link #fire} is true once, the frame the hold completes, and only then does the screen send the open
 * request. An early release rewinds the charge and sends nothing. 返回 (or Esc) plays the lift backwards and puts the cards
 * back. Pure state, driven by the screen's clock.
 */
public final class ChestStage {
    private final HoldToOpen hold = new HoldToOpen();
    private long chosen = -1, back = -1, backFrom;
    private boolean reduced, sent;

    /** 选择: stage the chosen card (or, while it is going back, lift it again from where it stands). Sends nothing. */
    public void choose(long now, boolean reducedMotion) {
        if (chosen >= 0 && back < 0) { return; }
        long from = back >= 0 ? lift(now) : 0;
        chosen = now - from; back = -1; sent = false; reduced = reducedMotion; hold.cancel();
    }
    /**
     * 选择 pressed. 跳过动画 on ({@code skip}): true, the caller sends the open request right away (no lift, no wait, no hold;
     * the opening goes straight into the flash). Off: stages the card and returns false; the hold sends it later.
     */
    public boolean select(long now, boolean skip, boolean reducedMotion) {
        if (skip) { reset(); return true; }
        choose(now, reducedMotion); return false;
    }
    /**
     * Whether the claim window shows its notice lines. Once 跳过动画's 选择 has sent the request ({@code directSent}) the
     * charged chest and the flash are the feedback: the "waiting" line would only add a window step 200 ms before the
     * grant and vanish with it. A request the server never answers still says so (the timeout notice shows), and any
     * notice that is not the waiting line (a refusal, quarantine, command preview) shows as before.
     */
    public static boolean claimNoticeShown(boolean directSent, boolean waiting, boolean timedOut) {
        return !(directSent && waiting && !timedOut);
    }
    /**
     * The claim screen's main button: 跳过动画 on, one click opens the chest, so it reads 开启 (the reopen confirm's own
     * word); off, it stays 选择 (choose, then hold to open).
     */
    public static String selectKey(boolean skip) { return skip ? "saodg.reward.again_ok" : "saodg.reward.chest_select"; }
    /** How long the two words cross-fade when 跳过动画 is ticked or unticked. */
    public static final long LABEL_FADE = 160;
    /** The share of 开启 in the cross-fade, eased toward {@code skip} by {@code dt} ms. */
    public static float labelMix(float mix, boolean skip, long dt) {
        float step = Math.max(0, dt) / (float) LABEL_FADE;
        return skip ? Math.min(1, mix + step) : Math.max(0, mix - step);
    }
    /** Staged, including while the card is going back. */
    public boolean staged() { return chosen >= 0; }
    public boolean returning() { return back >= 0; }
    /** The hold completed and the request went out; waiting for the grant. */
    public boolean sent() { return sent; }
    /** Lift time 0..{@link RewardOpening#LIFT} for the painter; it runs backwards after 返回. Reduced motion: no lift. */
    public long lift(long now) {
        if (chosen < 0) { return 0; }
        if (back >= 0) { return reduced ? 0 : Math.max(0, backFrom - (now - back)); }
        return reduced ? RewardOpening.LIFT : Math.min(RewardOpening.LIFT, now - chosen);
    }
    /** The card stands lifted and waits: holding it is accepted. */
    public boolean ready(long now) { return chosen >= 0 && back < 0 && !sent && lift(now) >= RewardOpening.LIFT; }
    /** Mouse down on the lifted card (or Enter/Space). Ignored before the card has lifted, while going back or once sent. */
    public void press(long now) { if (ready(now)) { hold.press(now); } }
    /** Mouse up: an early release rewinds the charge and sends nothing. */
    public void release(long now) { hold.release(now); }
    /** The open request can no longer be sent (waiting, screen changed): drop the hold without sending. */
    public void cancelHold() { if (!sent) { hold.cancel(); } }
    public boolean holding() { return hold.holding(); }
    /** Call every frame; true exactly once, the frame a full hold completes. That is the only moment to send the request. */
    public boolean fire(long now) {
        if (chosen < 0 || back >= 0 || sent) { return false; }
        if (hold.update(now)) { sent = true; return true; }
        return false;
    }
    /** 返回: the card goes back (lift reversed), the hold is dropped. False (nothing happens) once the request is sent. */
    public boolean back(long now) {
        if (chosen < 0 || back >= 0 || sent) { return false; }
        backFrom = lift(now); back = now; hold.cancel(); return true;
    }
    /** Call every frame while going back; true once the reverse has finished and the tier cards stand again (state cleared). */
    public boolean settleBack(long now) {
        if (back >= 0 && lift(now) <= 0) { reset(); return true; }
        return false;
    }
    /** Charge 0..1 (linear, so a full hold is exactly 1 s of charge); full once sent. */
    public float charge(long now) { return sent ? 1 : back >= 0 ? 0 : hold.charge(now); }
    /** The ring's fill: linear with the hold, so its last segment lights exactly at 1000 ms; full once sent. */
    public float ring(long now) { return charge(now); }
    /** 长按宝箱开启 shows while the lifted card waits untouched. */
    public boolean hint(long now) { return ready(now) && !hold.holding() && hold.charge(now) <= 0; }
    /** The opening took over, the request failed, or the screen changed: back to the tier cards, nothing sent. */
    public void reset() { chosen = back = -1; sent = false; hold.cancel(); }
}
