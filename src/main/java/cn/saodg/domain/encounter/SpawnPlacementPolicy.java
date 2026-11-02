package cn.saodg.domain.encounter;

/** Frozen spatial preferences. Player avoidance is a preference, collision spacing is mandatory. */
public record SpawnPlacementPolicy(double bodySpacing, double avoidPlayersRadius, boolean rangedHighGround) {
    public static final SpawnPlacementPolicy LEGACY = new SpawnPlacementPolicy(.15, 0, true);
    public static final SpawnPlacementPolicy DEFAULT = new SpawnPlacementPolicy(.15, 4, true);

    public SpawnPlacementPolicy {
        if (!Double.isFinite(bodySpacing) || bodySpacing < 0 || bodySpacing > 2
                || !Double.isFinite(avoidPlayersRadius) || avoidPlayersRadius < 0 || avoidPlayersRadius > 16) {
            throw new IllegalArgumentException("invalid spawn placement policy");
        }
    }

    public double score(int inCell, double separationSquared, boolean upperRangedSpot, double nearestPlayerSquared) {
        if (avoidPlayersRadius > 0 && nearestPlayerSquared < avoidPlayersRadius * avoidPlayersRadius) {
            return -100_000_000 + nearestPlayerSquared;
        }
        return (rangedHighGround && upperRangedSpot ? 10_000_000 : 0)
                - inCell * 1_000_000 + Math.min(10000, separationSquared);
    }
}
