package cn.saodg.domain.encounter;

import java.util.List;

/** Frozen at admission. Explicit counts retain mandatory stars and existing isolation budgets. */
public record EncounterTuning(String enemyType, int enemyCount, double healthMultiplier,
                              double attackMultiplier, boolean supportMobs, EncounterProfile profile, SpawnPlacementPolicy placement) {
    public EncounterTuning(String type, int count, double health, double attack, boolean support, EncounterProfile profile) {
        this(type, count, health, attack, support, profile, SpawnPlacementPolicy.LEGACY);
    }
    public EncounterTuning(String type, int count, double health, double attack, boolean support) {
        this(type, count, health, attack, support, EncounterProfile.LEGACY);
    }
    public EncounterTuning withProfile(EncounterProfile value) {
        return new EncounterTuning(enemyType, enemyCount, healthMultiplier, attackMultiplier, supportMobs, value, placement);
    }
    public static final List<String> TYPES = List.of("AUTO", "CONSTRUCTS", "minecraft:zombie", "minecraft:husk", "minecraft:spider", "minecraft:vindicator");
    public static final EncounterTuning DEFAULT = new EncounterTuning("AUTO", 0, 1, 1, true);
    public EncounterTuning {
        if (profile == null || placement == null || !TYPES.contains(enemyType) || enemyCount < 0 || enemyCount > EncounterBalance.WAVE_CAP
                || !Double.isFinite(healthMultiplier) || healthMultiplier < .1 || healthMultiplier > 10
                || !Double.isFinite(attackMultiplier) || attackMultiplier < .1 || attackMultiplier > 10) {
            throw new IllegalArgumentException("invalid encounter tuning");
        }
    }
    public int population(int authored, int cells, int starred, int waves) {
        int requested = enemyCount == 0 ? (int) Math.ceil(EncounterBalance.population(authored, cells) * profile.density()) : enemyCount;
        return Math.min(Math.max(starred, requested), Math.min(EncounterBalance.WAVE_CAP, Math.max(cells, starred + EncounterBalance.OPTIONAL_BUDGET / waves)));
    }
}
