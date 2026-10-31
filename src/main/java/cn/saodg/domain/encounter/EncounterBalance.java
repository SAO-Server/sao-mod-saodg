package cn.saodg.domain.encounter;

/** Population budgets only. Combat attributes and damage remain with the entity's native owner. */
public final class EncounterBalance {
    public static int population(int authored, int cells) {
        if (authored < 1 || authored > 16 || cells < 1 || cells > 36) { throw new IllegalArgumentException("invalid population"); }
        return Math.min(16, Math.max(authored, 6 + cells * 2));
    }

    /** Keep optional survivors from earlier rooms below 48 even when only stars are killed.
     * The existing 64-body run budget then retains headroom for required mobs and boss guards. */
    public static int population(int authored, int cells, int starred, int totalWaves) {
        if (starred < 1 || starred > authored || totalWaves < 1) { throw new IllegalArgumentException("invalid wave allocation"); }
        return Math.min(population(authored, cells), Math.max(cells, starred + 48 / totalWaves));
    }

    private EncounterBalance() {}
}
