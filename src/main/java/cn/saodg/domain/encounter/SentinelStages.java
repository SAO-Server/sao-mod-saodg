package cn.saodg.domain.encounter;

/** Threshold damage is clamped before death; a single hit cannot skip the seal intermission. */
public final class SentinelStages {
    public enum Phase { FIRST, SEALS, SECOND, FINAL, DEFEATED }
    private Phase phase = Phase.FIRST;
    private final float firstThreshold;
    private final float finalThreshold;
    private final java.util.Set<Integer> seals = new java.util.HashSet<>();
    public SentinelStages() { this(.70F, .35F); }
    public SentinelStages(float firstThreshold, float finalThreshold) {
        if (!Float.isFinite(firstThreshold) || !Float.isFinite(finalThreshold) || finalThreshold <= 0 || firstThreshold >= 1 || firstThreshold <= finalThreshold) {
            throw new IllegalArgumentException("invalid sentinel thresholds");
        }
        this.firstThreshold = firstThreshold; this.finalThreshold = finalThreshold;
    }
    public Phase phase() { return phase; }
    public java.util.Set<Integer> seals() { return java.util.Set.copyOf(seals); }

    public float permittedDamage(float health, float maximum, float requested) {
        if (!Float.isFinite(health) || !Float.isFinite(maximum) || !Float.isFinite(requested) || maximum <= 0 || requested <= 0) { return 0; }
        return switch (phase) {
            case SEALS, DEFEATED -> 0;
            case FIRST -> Math.min(requested, Math.max(0, health - maximum * firstThreshold));
            case SECOND -> Math.min(requested, Math.max(0, health - maximum * finalThreshold));
            case FINAL -> requested;
        };
    }
    public boolean observeHealth(float health, float maximum) {
        if (phase == Phase.FIRST && health <= maximum * firstThreshold + .01F) { phase = Phase.SEALS; return true; }
        if (phase == Phase.SECOND && health <= maximum * finalThreshold + .01F) { phase = Phase.FINAL; return true; }
        return false;
    }
    public boolean activateSeal(int seal, boolean addsCleared) {
        if (phase != Phase.SEALS || seal < 0 || seal > 1) { return false; }
        boolean added = seals.add(seal);
        if (seals.size() == 2 && addsCleared) { phase = Phase.SECOND; }
        return added;
    }
    public boolean releaseSeals(boolean addsCleared) {
        if (phase == Phase.SEALS && seals.size() == 2 && addsCleared) { phase = Phase.SECOND; return true; }
        return false;
    }
    public boolean finalDeath() {
        if (phase != Phase.FINAL) { return false; }
        phase = Phase.DEFEATED; return true;
    }
}
