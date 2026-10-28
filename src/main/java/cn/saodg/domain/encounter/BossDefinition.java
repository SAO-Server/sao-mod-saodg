package cn.saodg.domain.encounter;

public record BossDefinition(String version, double health, double attack, float firstThreshold, float finalThreshold,
                             int guardCount, double guardHealth, double guardAttack, int intermissionTicks,
                             int windupTicks, int firstInterval, int secondInterval, int finalInterval,
                             double cleaveRadius, double slamRadius, double chargeDistance, double chargeWidth, SentinelCadence cadence) {
    public BossDefinition(String version, double health, double attack, float firstThreshold, float finalThreshold,
                          int guardCount, double guardHealth, double guardAttack, int intermissionTicks,
                          int windupTicks, int firstInterval, int secondInterval, int finalInterval,
                          double cleaveRadius, double slamRadius, double chargeDistance, double chargeWidth) {
        this(version, health, attack, firstThreshold, finalThreshold, guardCount, guardHealth, guardAttack, intermissionTicks,
                windupTicks, firstInterval, secondInterval, finalInterval, cleaveRadius, slamRadius, chargeDistance, chargeWidth,
                new SentinelCadence(Math.max(12, (int) Math.ceil(chargeDistance)), 1, secondInterval, finalInterval));
    }
    public BossDefinition {
        if (version == null || version.isBlank() || !Double.isFinite(health) || health < 1 || health > 100000
                || !Double.isFinite(attack) || attack < 0 || attack > 1000 || !Float.isFinite(firstThreshold) || !Float.isFinite(finalThreshold)
                || firstThreshold <= finalThreshold || firstThreshold >= 1 || finalThreshold <= 0
                || guardCount < 1 || guardCount > 8 || !Double.isFinite(guardHealth) || guardHealth < 1 || guardHealth > 100000
                || !Double.isFinite(guardAttack) || guardAttack < 0 || guardAttack > 1000 || intermissionTicks < 100 || intermissionTicks > 7200
                || windupTicks < 10 || windupTicks > 200 || firstInterval < windupTicks || secondInterval < windupTicks || finalInterval < windupTicks
                || firstInterval > 2400 || secondInterval > 2400 || finalInterval > 2400
                || !Double.isFinite(cleaveRadius) || cleaveRadius < 1 || cleaveRadius > 16 || !Double.isFinite(slamRadius) || slamRadius < 1 || slamRadius > 16
                || !Double.isFinite(chargeDistance) || chargeDistance < 1 || chargeDistance > 24 || !Double.isFinite(chargeWidth) || chargeWidth < .5 || chargeWidth > 4
                || cadence == null || chargeDistance > cadence.chargeTicks()) {
            throw new IllegalArgumentException("invalid boss definition");
        }
    }
}
