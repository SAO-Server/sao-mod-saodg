package cn.saodg.platform.forge;

import net.minecraftforge.common.ForgeConfigSpec;

public final class SaodgConfig {
    public enum Preset { STANDALONE, SAO_SERVER }

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.EnumValue<Preset> PRESET;
    public static final ForgeConfigSpec.IntValue MAX_PLAYERS;
    public static final ForgeConfigSpec.IntValue MAX_CONCURRENT_RUNS;
    public static final ForgeConfigSpec.IntValue LOBBY_TIMEOUT_TICKS;
    public static final ForgeConfigSpec.IntValue GENERATION_TIMEOUT_TICKS;
    public static final ForgeConfigSpec.IntValue RECONNECT_WINDOW_TICKS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_DEVELOPMENT_RUNS;
    public static final ForgeConfigSpec.BooleanValue UNRESTRICTED_DEVELOPMENT_ENTRY;
    public static final ForgeConfigSpec.IntValue BLOCK_BUDGET;
    public static final ForgeConfigSpec.BooleanValue ENABLE_DEVELOPMENT_REWARDS;
    public static final ForgeConfigSpec.BooleanValue DEVELOPMENT_MATERIAL_REWARDS;
    public static final ForgeConfigSpec.BooleanValue DEVELOPMENT_VANILLA_ENEMIES;
    public static final ForgeConfigSpec.BooleanValue CUSTOM_ENCOUNTER_SKILLS;
    public static final ForgeConfigSpec.BooleanValue NATIVE_ENCOUNTER_MOBS;
    public static final ForgeConfigSpec.BooleanValue ALLOW_LEGACY_KILL_OBJECTIVES;
    public static final ForgeConfigSpec.BooleanValue REQUIRE_EXTERNAL_ASSET_FENCE_WITH_KUBEJS;
    public static final ForgeConfigSpec.BooleanValue RETURN_HUB_ENABLED;
    public static final ForgeConfigSpec.ConfigValue<String> RETURN_HUB_DIMENSION;
    public static final ForgeConfigSpec.DoubleValue RETURN_HUB_X;
    public static final ForgeConfigSpec.DoubleValue RETURN_HUB_Y;
    public static final ForgeConfigSpec.DoubleValue RETURN_HUB_Z;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("dungeon");
        UNRESTRICTED_DEVELOPMENT_ENTRY = builder.comment("Open generation/start for development, including existing worlds: bypass the old opt-in, preset acceptance, level/clear prerequisites, minimum party size and script admission policy. Actual player, storage, asset, return and instance-isolation checks remain. Set false to restore restricted admission.")
                .define("unrestrictedDevelopmentEntry", true);
        ENABLE_DEVELOPMENT_RUNS = builder.comment("Legacy standalone opt-in, used only when unrestrictedDevelopmentEntry is false.")
                .define("enableDevelopmentRuns", false);
        ENABLE_DEVELOPMENT_REWARDS = builder.comment("Only newly started development runs; grants the selected development items and dungeon XP, never SAO money.")
                .define("enableDevelopmentRewards", false);
        DEVELOPMENT_MATERIAL_REWARDS = builder.comment("Explicit isolated-world experiment. Only new reward-enabled runs use their declared material profile; quantities/chances are not an economy release.")
                .define("developmentMaterialRewards", false);
        DEVELOPMENT_VANILLA_ENEMIES = builder.comment("Temporary route testing: new development runs use a randomized registered vanilla zombie/husk/spider/vindicator pool for ordinary waves; guards remain zombies. Boss mechanics remain independent; frozen per run.")
                .define("developmentVanillaEnemies", true);
        CUSTOM_ENCOUNTER_SKILLS = builder.comment("Enable SAODG's scripted enemy/boss attacks and particle telegraphs. Temporarily disabled by default for native AI/performance testing; keys, waves and boss stages remain.")
                .define("customEncounterSkills", false);
        NATIVE_ENCOUNTER_MOBS = builder.comment("Use the pinned SAO/Cataclysm native roster when both mods are installed. New runs freeze this choice. Standalone environments retain the fallback roster.")
                .define("nativeEncounterMobs", true);
        ALLOW_LEGACY_KILL_OBJECTIVES = builder.comment("Snapshot for new runs: count managed dungeon enemies in vanilla kill score/statistics, legacy FTB KillTask and pack kill history. Does not disable native SAO kill XP.")
                .define("allowLegacyKillObjectives", false);
        BLOCK_BUDGET = builder.defineInRange("blockChangesPerTick", 2048, 128, 8192);
        PRESET = builder.comment("SAO_SERVER requires verified adapters; mod presence alone is insufficient.")
                .defineEnum("preset", Preset.STANDALONE);
        MAX_PLAYERS = builder.defineInRange("maxPlayers", 4, 1, 4);
        MAX_CONCURRENT_RUNS = builder.defineInRange("maxConcurrentRuns", 2, 1, 2);
        LOBBY_TIMEOUT_TICKS = builder.defineInRange("lobbyTimeoutTicks", 2400, 20, 72000);
        GENERATION_TIMEOUT_TICKS = builder.defineInRange("generationTimeoutTicks", 600, 20, 72000);
        RECONNECT_WINDOW_TICKS = builder.defineInRange("reconnectWindowTicks", 2400, 20, 72000);
        builder.pop();
        builder.push("safeReturn");
        RETURN_HUB_ENABLED = builder.comment("If the original return point is unsafe or unavailable, try this public hub before overworld spawn. Never builds a platform or permits the dungeon dimension.")
                .define("hubEnabled", false);
        RETURN_HUB_DIMENSION = builder.define("hubDimension", "minecraft:overworld");
        RETURN_HUB_X = builder.defineInRange("hubX", 0.5, -29999900.0, 29999900.0);
        RETURN_HUB_Y = builder.defineInRange("hubY", 64.0, -2048.0, 2048.0);
        RETURN_HUB_Z = builder.defineInRange("hubZ", 0.5, -29999900.0, 29999900.0);
        builder.pop();
        builder.push("integration");
        REQUIRE_EXTERNAL_ASSET_FENCE_WITH_KUBEJS = builder.comment("Require an explicit current-epoch external asset owner check when KubeJS is installed. Pure standalone without KubeJS is unaffected; SAO_SERVER always requires it. Once registered, reload cannot silently remove this constraint.")
                .define("requireExternalAssetFenceWithKubeJs", true);
        builder.pop();
        SPEC = builder.build();
    }

    private SaodgConfig() {}

    public static boolean developmentEntryEnabled() {
        return UNRESTRICTED_DEVELOPMENT_ENTRY.get()
                || ENABLE_DEVELOPMENT_RUNS.get() && PRESET.get() == Preset.STANDALONE;
    }
}
