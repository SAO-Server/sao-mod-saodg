package cn.saodg.client;

import net.minecraftforge.common.ForgeConfigSpec;

public final class ClientOptions {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue HUD;
    public static final ForgeConfigSpec.BooleanValue MINIMAP;
    public static final ForgeConfigSpec.BooleanValue TEAM;
    public static final ForgeConfigSpec.DoubleValue SCALE;
    /** Relative size of the room map inside the HUD; the HUD text and overall scale stay independent. */
    public static final ForgeConfigSpec.DoubleValue MAP_SIZE;
    public static final ForgeConfigSpec.DoubleValue X;
    public static final ForgeConfigSpec.DoubleValue Y;
    /** 跳过动画: the chest opening plays its quick version. */
    public static final ForgeConfigSpec.BooleanValue QUICK_OPENING;
    /** Boss impacts only; multiplies the vanilla distortion slider. 0 turns it off. */
    public static final ForgeConfigSpec.DoubleValue CAMERA_SHAKE;
    /** Default preserves the current pack-following/dark fallback; standalone painters can choose either theme. */
    public static final ForgeConfigSpec.ConfigValue<String> THEME;
    static {
        var builder = new ForgeConfigSpec.Builder(); builder.push("display");
        HUD = builder.define("showHud", true); MINIMAP = builder.define("showMinimap", true);
        TEAM = builder.define("showTeam", false);
        SCALE = builder.defineInRange("hudScale", .85, .5, 2.0);
        MAP_SIZE = builder.defineInRange("mapScale", 1.0, .75, 1.25);
        X = builder.defineInRange("hudAnchorX", HudDock.DEFAULT_X, 0, 1.0); Y = builder.defineInRange("hudAnchorY", HudDock.DEFAULT_Y, 0, 1.0);
        // Forge validates absent keys with null before supplying the default.
        THEME = builder.defineInList("theme", "follow_pack", java.util.Arrays.asList("follow_pack", "light", "dark", "auto"));
        builder.pop(); builder.push("reward");
        QUICK_OPENING = builder.comment("跳过动画: play the quick chest opening").define("quickChestOpening", false);
        builder.pop(); builder.push("combat");
        CAMERA_SHAKE = builder.comment("镜头震动: how far impacts nearby and hits you take move the camera, 0 disables it").defineInRange("cameraShake", 1.0, 0, 1);
        builder.pop(); SPEC = builder.build();
    }
    private ClientOptions() {}
}
