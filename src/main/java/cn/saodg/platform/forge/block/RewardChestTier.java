package cn.saodg.platform.forge.block;

import net.minecraft.util.StringRepresentable;

public enum RewardChestTier implements StringRepresentable {
    COMMON("common"), FINE("fine"), TREASURED("treasured");
    private final String id;
    RewardChestTier(String id) { this.id = id; }
    @Override public String getSerializedName() { return id; }
    public static RewardChestTier forChoice(String id) {
        for (var tier : values()) { if (tier.id.equals(id)) { return tier; } }
        return COMMON;
    }
}
