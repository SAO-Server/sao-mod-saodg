package cn.saodg.domain.encounter;

/** Population budgets only. Combat attributes and damage remain with the entity's native owner. */
public final class EncounterBalance {
    /** Live bodies one room may field in a single wave. */
    public static final int WAVE_CAP = 64;
    /** Live bodies one run may keep registered across its waves. */
    public static final int RUN_CAP = 384;
    /** Live bodies every concurrent run may share on one server. */
    public static final int GLOBAL_CAP = 1024;
    /** Extra optional bodies one long route may leave standing behind the mandatory stars. */
    public static final int OPTIONAL_BUDGET = 256;

    public static int population(int authored, int cells) {
        if (authored < 1 || authored > WAVE_CAP || cells < 1 || cells > 36) { throw new IllegalArgumentException("invalid population"); }
        return Math.min(WAVE_CAP, Math.max(authored, (int) Math.ceil(16 * Math.pow(1.6, cells - 1))));
    }

    /** Keep optional survivors from earlier rooms below {@link #OPTIONAL_BUDGET} even when only stars are killed.
     * The existing run budget then retains headroom for required mobs and boss guards. */
    public static int population(int authored, int cells, int starred, int totalWaves) {
        if (starred < 1 || starred > authored || totalWaves < 1) { throw new IllegalArgumentException("invalid wave allocation"); }
        return Math.min(population(authored, cells), starred + OPTIONAL_BUDGET / totalWaves);
    }

    /** Zero means wait for capacity; required stars must never be partially spawned. */
    public static int availablePopulation(int requested, int required, int liveRun, int liveGlobal) {
        if (required < 1 || requested < required || requested > WAVE_CAP || liveRun < 0 || liveGlobal < liveRun) {
            throw new IllegalArgumentException("invalid wave capacity");
        }
        int available = Math.min(RUN_CAP - liveRun, GLOBAL_CAP - liveGlobal);
        return available < required ? 0 : Math.min(requested, available);
    }

    private EncounterBalance() {}
}
