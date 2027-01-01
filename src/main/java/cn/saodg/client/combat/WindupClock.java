package cn.saodg.client.combat;

import cn.saodg.platform.forge.CombatEffects;

/**
 * How far a windup has come on the server, as well as this client can tell. The first message starts it at full speed, and
 * every repeated one shows how fast the server really runs. From then on the sweep runs slower or faster instead of
 * jumping, so it still fills up together with the blow, and it never turns back.
 */
final class WindupClock {
    /** Client ticks without a word after which an attack is given up. The server repeats itself often enough to be heard within this even at an eighth of its speed. */
    static final int PATIENCE_TICKS = 40;
    /** How far the sweep may run ahead of the last word: a repeat that is this late means that the server is slow, not that the blow is near. */
    static final int LEAD_TICKS = CombatEffects.RESYNC_INTERVAL + 3;
    private final int length, start;
    private int first, heardAt, heard, from;
    private float shown, pace = 1;

    WindupClock(int clock, int elapsed, int length) {
        this.length = length; start = heardAt = from = clock; first = heard = elapsed; shown = elapsed;
    }
    void hear(int clock, int elapsed) {
        heardAt = clock; if (elapsed <= heard) { return; }
        // Several messages held up together: nothing is drawn yet, so the last one is where it starts.
        if (clock <= start) { shown = first = heard = elapsed; return; }
        float now = elapsed(clock, 0), speed = Math.max(.05F, Math.min(1.5F, (elapsed - first) / (float) (clock - start))), left = Math.max(1, (length - elapsed) / speed);
        shown = now; from = clock; heard = elapsed; pace = Math.max(0, length - now) / left;
    }
    /** Ticks since the windup began, counted by the server. */
    float elapsed(int clock, float partial) { return Math.min(heard + LEAD_TICKS, shown + pace * (clock - from + partial)); }
    /** Whether the blow is no more than this many of the client's own ticks away, at the pace the sweep runs now. */
    boolean due(int clock, int ticks) { return length - elapsed(clock, 0) <= ticks * pace; }
    boolean silent(int clock) { return clock - heardAt >= PATIENCE_TICKS; }
}
