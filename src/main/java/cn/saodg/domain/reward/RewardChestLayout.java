package cn.saodg.domain.reward;

/** Stable tier positions: four inward-facing corners, then the fifth tier at the center. */
public final class RewardChestLayout {
    public static final double HALF_SIDE = 4;
    public record Slot(double x, double z, float yaw) {}

    public static Slot slot(int tier, float centerYaw) {
        return switch (tier) {
            case 0 -> new Slot(-HALF_SIDE, -HALF_SIDE, -45);
            case 1 -> new Slot(HALF_SIDE, -HALF_SIDE, 45);
            case 2 -> new Slot(HALF_SIDE, HALF_SIDE, 135);
            case 3 -> new Slot(-HALF_SIDE, HALF_SIDE, -135);
            case 4 -> new Slot(0, 0, centerYaw);
            default -> throw new IllegalArgumentException("unknown reward chest tier");
        };
    }

    private RewardChestLayout() {}
}
