package cn.saodg.domain.encounter;

/** One windup produces one impact or interruption. Missed ticks cannot produce catch-up attacks. */
public final class EnemyAttackCycle {
    public enum Outcome { NONE, IMPACT, INTERRUPTED }
    private final EnemyBehavior behavior;
    private long readyAt;
    private long impactAt = -1;
    public EnemyAttackCycle(EnemyBehavior behavior, long readyAt) {
        if (behavior == null || readyAt < 0) { throw new IllegalArgumentException("invalid attack cycle"); }
        this.behavior = behavior; this.readyAt = readyAt;
    }
    public boolean ready(long tick) { return impactAt < 0 && tick >= readyAt; }
    public boolean windingUp() { return impactAt >= 0; }
    public boolean begin(long tick) {
        if (!ready(tick)) { return false; }
        impactAt = Math.addExact(tick, behavior.windupTicks()); return true;
    }
    public Outcome advance(long tick, boolean damaged) {
        if (!windingUp()) { return Outcome.NONE; }
        if (damaged && behavior.interruptible()) { cancel(tick); return Outcome.INTERRUPTED; }
        if (tick < impactAt) { return Outcome.NONE; }
        cancel(tick); return Outcome.IMPACT;
    }
    public void cancel(long tick) { impactAt = -1; readyAt = Math.addExact(tick, behavior.recoveryTicks()); }
    public long readyAt() { return readyAt; }
}
