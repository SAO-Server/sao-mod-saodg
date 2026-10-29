package cn.saodg.domain.encounter;

import java.util.List;

public record EncounterDefinition(String version, List<Wave> waves) {
    public record Miniboss(int index, String name, double health, double attack) {
        public Miniboss {
            if (index < 0 || index > 15 || name == null || !name.matches("entity\\.saodg\\.miniboss\\.[a-z_]{1,48}")
                    || !Double.isFinite(health) || health < 1 || health > 100000 || !Double.isFinite(attack) || attack < 0 || attack > 1000) {
                throw new IllegalArgumentException("invalid miniboss definition");
            }
        }
    }
    public record Wave(String entity, int count, double health, double attack, int prepareTicks, int timeoutTicks, List<EnemyBehavior> behaviors, int starredCount, Miniboss miniboss) {
        public Wave(String entity, int count, double health, double attack, int prepareTicks, int timeoutTicks, List<EnemyBehavior> behaviors, int starredCount) {
            this(entity, count, health, attack, prepareTicks, timeoutTicks, behaviors, starredCount, null);
        }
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
                    || behaviors.size() > count || starredCount < 1 || starredCount > count
                    || miniboss != null && (miniboss.index() >= starredCount || behaviors.isEmpty())) {
                throw new IllegalArgumentException("invalid managed encounter wave");
            }
        }
        public boolean isMiniboss(int index) { return miniboss != null && miniboss.index() == index; }
        public double baseHealth(int index, boolean vanilla) { return isMiniboss(index) ? miniboss.health() : vanilla ? 20 : health; }
        public double baseAttack(int index, boolean vanilla) { return isMiniboss(index) ? miniboss.attack() : vanilla ? 3 : attack; }
    }
    public EncounterDefinition {
        waves = List.copyOf(waves);
        if (version == null || version.isBlank() || waves.isEmpty() || waves.size() > 16) { throw new IllegalArgumentException("invalid encounter definition"); }
    }
}
