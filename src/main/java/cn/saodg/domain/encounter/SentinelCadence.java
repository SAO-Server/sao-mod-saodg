package cn.saodg.domain.encounter;

/** Attack order and recovery windows. Does not change native player stats or invent damage multipliers. */
public record SentinelCadence(int chargeTicks, int secondCharges, int chainRecoveryTicks, int finalWindowTicks, boolean targetedSlam) {
    public SentinelCadence(int chargeTicks, int secondCharges, int chainRecoveryTicks, int finalWindowTicks) {
        this(chargeTicks, secondCharges, chainRecoveryTicks, finalWindowTicks, false);
    }
    public SentinelCadence {
        if (chargeTicks < 6 || chargeTicks > 40 || secondCharges < 1 || secondCharges > 3
                || chainRecoveryTicks < 10 || chainRecoveryTicks > 2400 || finalWindowTicks < 10 || finalWindowTicks > 2400) {
            throw new IllegalArgumentException("invalid sentinel cadence");
        }
    }
    public int kind(SentinelStages.Phase phase, long attack) {
        if (attack < 0 || phase != SentinelStages.Phase.FIRST && phase != SentinelStages.Phase.SECOND && phase != SentinelStages.Phase.FINAL) { throw new IllegalArgumentException("sentinel is not attacking"); }
        int slot = (int) (attack % (phase == SentinelStages.Phase.FIRST ? 2 : phase == SentinelStages.Phase.SECOND ? secondCharges + 2 : 3));
        return slot < 2 ? slot : 2;
    }
    public int recovery(SentinelStages.Phase phase, long attack, BossDefinition definition) {
        if (attack < 0) { throw new IllegalArgumentException("negative attack number"); }
        return switch (phase) {
            case FIRST -> definition.firstInterval();
            case SECOND -> kind(phase, attack) == 2 && attack % (secondCharges + 2) != secondCharges + 1 ? chainRecoveryTicks : definition.secondInterval();
            case FINAL -> attack % 3 == 2 ? Math.max(definition.finalInterval(), finalWindowTicks) : definition.finalInterval();
            default -> throw new IllegalStateException("sentinel is not attacking");
        };
    }
    public boolean contains(int kind, double x, double z, double facingX, double facingZ, BossDefinition definition) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(facingX) || !Double.isFinite(facingZ)) { return false; }
        double length = Math.hypot(facingX, facingZ), distance = Math.hypot(x, z);
        if (kind == 1) { return distance <= definition.slamRadius() + 1.0E-6; }
        return kind == 0 && length > 1.0E-6 && distance <= definition.cleaveRadius() + 1.0E-6
                && (distance < 1.0E-6 || (x * facingX + z * facingZ) / (distance * length) >= .35 - 1.0E-6);
    }
    public static boolean chargeContains(double x, double z, double facingX, double facingZ, double length, double halfWidth) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(facingX) || !Double.isFinite(facingZ)
                || !Double.isFinite(length) || length < 0 || !Double.isFinite(halfWidth) || halfWidth <= 0) { return false; }
        double magnitude = Math.hypot(facingX, facingZ); if (magnitude < 1.0E-6) { return false; }
        double forward = (x * facingX + z * facingZ) / magnitude;
        double sideways = (x * -facingZ + z * facingX) / magnitude;
        return forward >= -1.0E-6 && forward <= length + 1.0E-6 && Math.abs(sideways) <= halfWidth + 1.0E-6;
    }
}
