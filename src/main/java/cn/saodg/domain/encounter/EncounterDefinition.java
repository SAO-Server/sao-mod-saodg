package cn.saodg.domain.encounter;

import java.util.List;

public record EncounterDefinition(String version, List<Wave> waves) {
    public record Wave(String entity, int count, double health, double attack, int prepareTicks, int timeoutTicks, List<EnemyBehavior> behaviors, int starredCount) {
        public Wave(String entity, int count, double health, double attack, int prepareTicks, int timeoutTicks) {
            this(entity, count, health, attack, prepareTicks, timeoutTicks, List.of(), count);
        }
        public Wave(String entity, int count, double health, double attack, int prepareTicks, int timeoutTicks, List<EnemyBehavior> behaviors) {
            this(entity, count, health, attack, prepareTicks, timeoutTicks, behaviors, count);
        }
        public Wave {
            behaviors = List.copyOf(behaviors);
            if (!"saodg:ruins_enemy".equals(entity) || count < 1 || count > 16 || !Double.isFinite(health) || health < 1 || health > 100000
                    || !Double.isFinite(attack) || attack < 0 || attack > 1000 || prepareTicks < 0 || prepareTicks > 1200 || timeoutTicks < 20 || timeoutTicks > 72000
                    || behaviors.size() > count || starredCount < 1 || starredCount > count) {
                throw new IllegalArgumentException("invalid managed encounter wave");
            }
        }
    }
    public EncounterDefinition {
        waves = List.copyOf(waves);
        if (version == null || version.isBlank() || waves.isEmpty() || waves.size() > 16) { throw new IllegalArgumentException("invalid encounter definition"); }
    }
}
