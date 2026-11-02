package cn.saodg.platform.forge.block;

import net.minecraft.util.StringRepresentable;

public enum RewardChestTier implements StringRepresentable {
    COMMON("common", 1.2F, 0xF1F5F9), FINE("fine", 1.35F, 0x55DD77),
    TREASURED("treasured", 1.5F, 0xBB77EE), CRIMSON("crimson", 1.65F, 0xFF5555),
    AZURE("azure", 1.8F, 0x55E5FF);
    private final String id;
    private final float scale;
    private final int color;
    RewardChestTier(String id, float scale, int color) { this.id = id; this.scale = scale; this.color = color; }
    public float scale() { return scale; }
    public float width() {
        // The four corner cases face diagonally; include their rotated footprint in the picking box.
        float rotation = this == AZURE ? 1F : (float) Math.sqrt(2);
        return scale * (12 + ordinal()) / 16F * rotation;
    }
    public float height() { return scale * switch (this) {
        case COMMON -> 10F / 16F; case FINE -> 11.6F / 16F; case TREASURED -> 15F / 16F;
        case CRIMSON -> 16F / 16F; case AZURE -> 19F / 16F;
    }; }
    public int color() { return color; }
    @Override public String getSerializedName() { return id; }
    public static RewardChestTier forChoice(String id) {
        for (var tier : values()) { if (tier.id.equals(id)) { return tier; } }
        return COMMON;
    }
}
