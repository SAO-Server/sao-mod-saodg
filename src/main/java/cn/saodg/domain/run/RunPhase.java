package cn.saodg.domain.run;

public enum RunPhase {
    LOBBY, GENERATING, READY, EXPLORING, BOSS_READY, BOSS_ACTIVE,
    SETTLING, FAILED, ABORTED, RETURNING, CLEANING, CLOSED;

    public boolean isCombatTimed() {
        return this == EXPLORING || this == BOSS_READY || this == BOSS_ACTIVE;
    }

    public boolean canTransitionTo(RunPhase next) {
        if (next == ABORTED) {
            return switch (this) {
                case LOBBY, GENERATING, READY, EXPLORING, BOSS_READY, BOSS_ACTIVE, SETTLING -> true;
                default -> false;
            };
        }
        if (next == FAILED) {
            return isCombatTimed();
        }
        return switch (this) {
            case LOBBY -> next == GENERATING;
            case GENERATING -> next == READY;
            case READY -> next == EXPLORING;
            case EXPLORING -> next == BOSS_READY;
            case BOSS_READY -> next == BOSS_ACTIVE;
            case BOSS_ACTIVE -> next == SETTLING;
            case SETTLING, FAILED, ABORTED -> next == RETURNING;
            case RETURNING -> next == CLEANING;
            case CLEANING -> next == CLOSED;
            case CLOSED -> false;
        };
    }
}
