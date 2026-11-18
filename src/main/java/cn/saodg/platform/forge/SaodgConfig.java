package cn.saodg.platform.forge;

import net.minecraftforge.common.ForgeConfigSpec;

public final class SaodgConfig {
    public static final java.util.List<String> DIFFICULTIES = java.util.List.of("trial", "standard", "elite", "extreme");
    public record DifficultySettings(ForgeConfigSpec.IntValue requiredFloor, ForgeConfigSpec.ConfigValue<String> enemyType,
                                     ForgeConfigSpec.IntValue enemyCount, ForgeConfigSpec.DoubleValue healthMultiplier,
                                     ForgeConfigSpec.DoubleValue attackMultiplier, ForgeConfigSpec.BooleanValue supportMobs) {
        public cn.saodg.domain.encounter.EncounterTuning snapshot() {
            return new cn.saodg.domain.encounter.EncounterTuning(enemyType.get(), enemyCount.get(), healthMultiplier.get(), attackMultiplier.get(), supportMobs.get(),
                    cn.saodg.domain.encounter.EncounterProfile.LEGACY, new cn.saodg.domain.encounter.SpawnPlacementPolicy(
                            SPAWN_BODY_SPACING.get(), SPAWN_AVOID_PLAYERS_RADIUS.get(), SPAWN_RANGED_HIGH_GROUND.get()));
        }
    }
    public static final java.util.Map<String, DifficultySettings> DIFFICULTY = new java.util.LinkedHashMap<>();
    public static final ForgeConfigSpec.BooleanValue REQUIRE_SAO_FLOORS;
    public static final ForgeConfigSpec.DoubleValue SPAWN_BODY_SPACING, SPAWN_AVOID_PLAYERS_RADIUS;
    public static final ForgeConfigSpec.BooleanValue SPAWN_RANGED_HIGH_GROUND;
    public static final ForgeConfigSpec.IntValue EXTREME_MAXIMUM_XP;
    public enum Preset { STANDALONE, SAO_SERVER }

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.EnumValue<Preset> PRESET;
    public static final ForgeConfigSpec.IntValue MAX_PLAYERS;
    public static final ForgeConfigSpec.IntValue MAX_CONCURRENT_RUNS;
    public static final ForgeConfigSpec.BooleanValue ADMIN_WATCH_ENABLED;
    public static final ForgeConfigSpec.IntValue LOBBY_TIMEOUT_TICKS;
    public static final ForgeConfigSpec.IntValue GENERATION_TIMEOUT_TICKS;
    public static final ForgeConfigSpec.IntValue RECONNECT_WINDOW_TICKS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_DEVELOPMENT_RUNS;
    public static final ForgeConfigSpec.BooleanValue UNRESTRICTED_DEVELOPMENT_ENTRY;
    public static final ForgeConfigSpec.IntValue BLOCK_BUDGET;
    public static final ForgeConfigSpec.DoubleValue GENERATION_SLICE_MS, BACKGROUND_GENERATION_SLICE_MS;
    public static final ForgeConfigSpec.BooleanValue BACKGROUND_PREGENERATION, SINGLEPLAYER_BACKGROUND_PREGENERATION;
    public static final ForgeConfigSpec.IntValue BACKGROUND_BLOCK_BUDGET;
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
    public static final ForgeConfigSpec.IntValue CLEANUP_BLOCK_BUDGET, UI_SYNC_INTERVAL_TICKS, SETTLEMENT_STAY_TICKS;
    public static final ForgeConfigSpec.IntValue ENEMY_GLOW_DELAY_TICKS, KEY_AUTO_PICKUP_TICKS, MATH_TALK_COOLDOWN_TICKS, WAYPOINT_DURATION_TICKS;
    public static final ForgeConfigSpec.DoubleValue KEY_PICKUP_RADIUS, MATH_INTERACTION_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue ROOM_DISCOVERY_MESSAGES;
    public static final ForgeConfigSpec.IntValue TRIAL_MAXIMUM_XP, STANDARD_MAXIMUM_XP, ELITE_MAXIMUM_XP, CIRCUIT_BONUS_XP, MATH_BONUS_XP;

    public static final ForgeConfigSpec.IntValue EVENT_CHANCE, EVENT_MAXIMUM, EVENT_SECONDS;
    public record EventRule(ForgeConfigSpec.BooleanValue enabled, ForgeConfigSpec.BooleanValue required, ForgeConfigSpec.IntValue experience) {}
    public static final java.util.Map<cn.saodg.domain.exploration.RoomEvent, EventRule> EVENTS = new java.util.EnumMap<>(cn.saodg.domain.exploration.RoomEvent.class);
    public static cn.saodg.domain.exploration.EventSettings eventSettings() {
        var rules = new java.util.EnumMap<cn.saodg.domain.exploration.RoomEvent, cn.saodg.domain.exploration.EventSettings.Rule>(cn.saodg.domain.exploration.RoomEvent.class);
        EVENTS.forEach((event, rule) -> rules.put(event, new cn.saodg.domain.exploration.EventSettings.Rule(rule.enabled().get(), rule.required().get(), rule.experience().get())));
        return new cn.saodg.domain.exploration.EventSettings(EVENT_CHANCE.get(), EVENT_MAXIMUM.get(), EVENT_SECONDS.get(), rules);
    }
    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("events");
        EVENT_CHANCE = builder.defineInRange("chancePercent", 35, 0, 100);
        EVENT_MAXIMUM = builder.defineInRange("maximumPerRun", 3, 0, 36);
        EVENT_SECONDS = builder.defineInRange("boonSeconds", 45, 1, 600);
        for (var event : cn.saodg.domain.exploration.RoomEvent.values()) {
            if (event == cn.saodg.domain.exploration.RoomEvent.NONE) { continue; }
            builder.push(event.name().toLowerCase(java.util.Locale.ROOT));
            EVENTS.put(event, new EventRule(builder.define("enabled", true), builder.define("requiredForClear", false), builder.defineInRange("bonusExperience", event.adventure() ? 60 : 0, 0, 100000)));
            builder.pop();
        }
        builder.pop();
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
        BLOCK_BUDGET = builder.comment("Immediate generation block budget per working tick.").defineInRange("blockChangesPerTick", 2048, 128, 8192);
        GENERATION_SLICE_MS = builder.comment("Cooperative foreground placement slice in milliseconds; block budget is an additional cap. Native callbacks may overrun a slice.")
                .defineInRange("generationSliceMs", 3.0, 0.1, 20.0);
        BACKGROUND_GENERATION_SLICE_MS = builder.comment("Cooperative background placement slice in milliseconds, independent of foreground generation.")
                .defineInRange("backgroundGenerationSliceMs", 1.0, 0.1, 20.0);
        BACKGROUND_PREGENERATION = builder.comment("Keep one spare ruins instance, initially standard difficulty, then the last requested difficulty. Uses a separate reserved slot; never admits players or grants rewards.")
                .define("backgroundPregeneration", true);
        SINGLEPLAYER_BACKGROUND_PREGENERATION = builder.comment("Allow background pregeneration in integrated singleplayer worlds, including LAN worlds. Also requires backgroundPregeneration.")
                .define("singleplayerBackgroundPregeneration", false);
        BACKGROUND_BLOCK_BUDGET = builder.comment("Background generation blocks per working tick. Runs only when foreground placement/cleanup is idle.")
                .defineInRange("backgroundBlockChangesPerTick", 128, 1, 8192);
        CLEANUP_BLOCK_BUDGET = builder.comment("Cleanup block changes per tick; 0 follows blockChangesPerTick. Ownership and foreign-content guards still apply.")
                .defineInRange("cleanupBlockChangesPerTick", 0, 0, 8192);
        PRESET = builder.comment("SAO_SERVER requires verified adapters; mod presence alone is insufficient.")
                .defineEnum("preset", Preset.STANDALONE);
        MAX_PLAYERS = builder.defineInRange("maxPlayers", 4, 1, 4);
        MAX_CONCURRENT_RUNS = builder.comment("Maximum number of active or reserved dungeon runs.")
                .defineInRange("maxConcurrentRuns", 2, 1, 4);
        ADMIN_WATCH_ENABLED = builder.comment("Allow operators to enter active dungeons as spectators with /saodg admin watch.")
                .define("adminWatchEnabled", true);
        LOBBY_TIMEOUT_TICKS = builder.comment("Idle preparation timeout. Successful roster, selection, readiness or new invitation changes renew it; reads and no-ops do not.").defineInRange("lobbyTimeoutTicks", 2400, 20, 72000);
        GENERATION_TIMEOUT_TICKS = builder.comment("Working ticks without placement/inspection/loading progress before abort. Slow but advancing time-budgeted generation does not timeout; background uses 20x this stall window.").defineInRange("generationTimeoutTicks", 600, 20, 72000);
        RECONNECT_WINDOW_TICKS = builder.defineInRange("reconnectWindowTicks", 2400, 20, 72000);
        SETTLEMENT_STAY_TICKS = builder.comment("Duration is selected when a new settlement scene starts; existing deadlines stay unchanged.")
                .defineInRange("settlementStayTicks", 2400, 20, 72000);
        builder.pop();
        builder.push("presentation");
        UI_SYNC_INTERVAL_TICKS = builder.defineInRange("uiSyncIntervalTicks", 10, 2, 100);
        ROOM_DISCOVERY_MESSAGES = builder.define("roomDiscoveryMessages", true);
        ENEMY_GLOW_DELAY_TICKS = builder.comment("Starred enemies snapshot their reveal deadline when spawned.")
                .defineInRange("enemyGlowDelayTicks", 200, 0, 2400);
        WAYPOINT_DURATION_TICKS = builder.defineInRange("waypointDurationTicks", 100, 20, 1200);
        builder.pop();
        builder.push("spawning");
        SPAWN_BODY_SPACING = builder.comment("Frozen for new runs. Extra collision spacing between bodies prepared in the same wave; never bypasses world collision checks.")
                .defineInRange("bodySpacing", .15, 0, 2);
        SPAWN_AVOID_PLAYERS_RADIUS = builder.comment("Frozen for new runs. Prefer safe wave positions outside this radius from living party members. If none exist, prefer the farthest safe position; 0 disables the preference.")
                .defineInRange("avoidPlayersRadius", 4.0, 0, 16);
        SPAWN_RANGED_HIGH_GROUND = builder.comment("Frozen for new runs. SAODG archers prefer surveyed platforms at least three blocks above the lowest surveyed floor.")
                .define("rangedHighGround", true);
        builder.pop();
        builder.push("interaction");
        KEY_AUTO_PICKUP_TICKS = builder.defineInRange("keyAutoPickupTicks", 100, 0, 1200);
        KEY_PICKUP_RADIUS = builder.defineInRange("keyPickupRadius", 2.0, 0.5, 6.0);
        MATH_TALK_COOLDOWN_TICKS = builder.defineInRange("mathTalkCooldownTicks", 5, 1, 100);
        MATH_INTERACTION_DISTANCE = builder.defineInRange("mathInteractionDistance", 6.0, 2.0, 8.0);
        builder.pop();
        builder.push("rewards");
        builder.comment("All five values are frozen at run creation. Base XP scales from half to the selected maximum with score; item/SAO wallet ownership is unchanged.");
        TRIAL_MAXIMUM_XP = builder.defineInRange("trialMaximumXp", 120, 0, 100000);
        STANDARD_MAXIMUM_XP = builder.defineInRange("standardMaximumXp", 240, 0, 100000);
        ELITE_MAXIMUM_XP = builder.defineInRange("eliteMaximumXp", 420, 0, 100000);
        CIRCUIT_BONUS_XP = builder.defineInRange("circuitBonusXp", 60, 0, 100000);
        MATH_BONUS_XP = builder.defineInRange("mathBonusXp", 30, 0, 100000);
        EXTREME_MAXIMUM_XP = builder.defineInRange("extremeMaximumXp", 640, 0, 100000);
        builder.pop();
        builder.push("difficulty");
        REQUIRE_SAO_FLOORS = builder.comment("Require authoritative SAO cleared-floor progress even when unrestrictedDevelopmentEntry is enabled. Standalone tests may explicitly disable this.").define("requireSaoFloors", true);
        for (int i = 0; i < DIFFICULTIES.size(); i++) {
            builder.push(DIFFICULTIES.get(i));
            var floor = builder.defineInRange("requiredFloor", i * 5, 0, 100);
            ForgeConfigSpec.ConfigValue<String> type = builder.define("enemyType", "AUTO", value -> value instanceof String s && cn.saodg.domain.encounter.EncounterTuning.TYPES.contains(s));
            var count = builder.comment("0 uses area-scaled population; 1-64 requests a per-wave count, clamped to mandatory stars and survivor budgets.").defineInRange("enemyCount", 0, 0, cn.saodg.domain.encounter.EncounterBalance.WAVE_CAP);
            double multiplier = new double[] {1, 1.25, 1.6, 2}[i];
            var health = builder.defineInRange("healthMultiplier", multiplier, .1, 10);
            var attack = builder.defineInRange("attackMultiplier", multiplier, .1, 10);
            var support = builder.define("supportMobs", true);
            DIFFICULTY.put(DIFFICULTIES.get(i), new DifficultySettings(floor, type, count, health, attack, support));
            builder.pop();
        }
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

    public static int cleanupBudget() {
        int cleanup = CLEANUP_BLOCK_BUDGET.get(); return cleanup == 0 ? BLOCK_BUDGET.get() : cleanup;
    }
    public static cn.saodg.domain.reward.RewardTuning rewardTuning() {
        return new cn.saodg.domain.reward.RewardTuning(TRIAL_MAXIMUM_XP.get(), STANDARD_MAXIMUM_XP.get(), ELITE_MAXIMUM_XP.get(), CIRCUIT_BONUS_XP.get(), MATH_BONUS_XP.get(), EXTREME_MAXIMUM_XP.get());
    }

    public static boolean developmentEntryEnabled() {
        return UNRESTRICTED_DEVELOPMENT_ENTRY.get()
                || ENABLE_DEVELOPMENT_RUNS.get() && PRESET.get() == Preset.STANDALONE;
    }
}
