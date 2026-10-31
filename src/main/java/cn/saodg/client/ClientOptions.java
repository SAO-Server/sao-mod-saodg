package cn.saodg.client;

import net.minecraftforge.common.ForgeConfigSpec;

public final class ClientOptions {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue HUD;
    public static final ForgeConfigSpec.BooleanValue MINIMAP;
    public static final ForgeConfigSpec.BooleanValue TEAM;
    public static final ForgeConfigSpec.DoubleValue SCALE;
    public static final ForgeConfigSpec.DoubleValue X;
    public static final ForgeConfigSpec.DoubleValue Y;
    /** 跳过动画: show the granted result directly, after the same full confirmation. */
    public static final ForgeConfigSpec.BooleanValue QUICK_OPENING;
    static {
        var builder = new ForgeConfigSpec.Builder(); builder.push("display");
        HUD = builder.define("showHud", true); MINIMAP = builder.define("showMinimap", true);
        TEAM = builder.define("showTeam", false);
        SCALE = builder.defineInRange("hudScale", .85, .5, 2.0);
        X = builder.defineInRange("hudAnchorX", HudDock.DEFAULT_X, 0, 1.0); Y = builder.defineInRange("hudAnchorY", HudDock.DEFAULT_Y, 0, 1.0);
        builder.pop(); builder.push("reward");
        QUICK_OPENING = builder.comment("跳过确认后的开箱动画，仍需长按确认").define("quickChestOpening", false);
        builder.pop(); SPEC = builder.build();
    }
    private ClientOptions() {}
}
