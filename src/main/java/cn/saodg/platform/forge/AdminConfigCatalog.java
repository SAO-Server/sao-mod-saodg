package cn.saodg.platform.forge;

import cn.saodg.domain.config.ConfigValueRules;
import cn.saodg.domain.config.ConfigValueRules.Kind;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.ForgeConfigSpec;
import java.util.*;

/** Explicit allowlist. A client can neither address arbitrary Forge settings nor select a file path. */
public final class AdminConfigCatalog {
    public enum Effect { LIVE, IDLE, NEW_RUN, NEW_SCENE, NEW_SPAWN }
    public record Entry(ForgeConfigSpec.ConfigValue<?> value, String group, Kind kind, Effect effect,
                        double minimum, double maximum, List<String> choices) {
        public String key() { return String.join(".", value.getPath()); }
        public String text() { return String.valueOf(value.get()); }
        public String defaultText() { return String.valueOf(value.getDefault()); }
        public Object parse(String input) {
            Object parsed = ConfigValueRules.parse(kind, input, minimum, maximum, choices);
            if (value.getDefault() instanceof SaodgConfig.Preset) { return SaodgConfig.Preset.valueOf((String) parsed); }
            return parsed;
        }
        @SuppressWarnings({"rawtypes", "unchecked"})
        public void set(Object parsed) { ((ForgeConfigSpec.ConfigValue) value).set(parsed); }
        public CompoundTag view(boolean defaults) {
            var tag = new CompoundTag(); tag.putString("key", key()); tag.putString("group", group);
            tag.putString("kind", kind.name()); tag.putString("effect", effect.name());
            tag.putString("value", defaults ? defaultText() : text()); tag.putString("default", defaultText());
            tag.putDouble("minimum", minimum); tag.putDouble("maximum", maximum);
            var list = new net.minecraft.nbt.ListTag(); choices.forEach(s -> list.add(net.minecraft.nbt.StringTag.valueOf(s))); tag.put("choices", list);
            return tag;
        }
    }
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    static {
        integer(SaodgConfig.EVENT_CHANCE, "events", 0, 100, Effect.NEW_RUN);
        integer(SaodgConfig.EVENT_MAXIMUM, "events", 0, 36, Effect.NEW_RUN);
        integer(SaodgConfig.EVENT_SECONDS, "events", 1, 600, Effect.NEW_RUN);
        SaodgConfig.EVENTS.values().forEach(rule -> {
            bool(rule.enabled(), "events", Effect.NEW_RUN);
            bool(rule.required(), "events", Effect.NEW_RUN);
            integer(rule.experience(), "events", 0, 100000, Effect.NEW_RUN);
        });
        decimal(SaodgConfig.SPAWN_BODY_SPACING, "difficulty", 0, 2, Effect.NEW_RUN);
        decimal(SaodgConfig.SPAWN_AVOID_PLAYERS_RADIUS, "difficulty", 0, 16, Effect.NEW_RUN);
        bool(SaodgConfig.SPAWN_RANGED_HIGH_GROUND, "difficulty", Effect.NEW_RUN);
        bool(SaodgConfig.REQUIRE_SAO_FLOORS, "difficulty", Effect.NEW_RUN);
        SaodgConfig.DIFFICULTY.values().forEach(settings -> {
            integer(settings.requiredFloor(), "difficulty", 0, 100, Effect.NEW_RUN);
            add(settings.enemyType(), "difficulty", Kind.ENUM, Effect.NEW_RUN, 0, 0, cn.saodg.domain.encounter.EncounterTuning.TYPES);
            integer(settings.enemyCount(), "difficulty", 0, cn.saodg.domain.encounter.EncounterBalance.WAVE_CAP, Effect.NEW_RUN);
            decimal(settings.healthMultiplier(), "difficulty", .1, 10, Effect.NEW_RUN);
            decimal(settings.attackMultiplier(), "difficulty", .1, 10, Effect.NEW_RUN);
            bool(settings.supportMobs(), "difficulty", Effect.NEW_RUN);
        });
        integer(SaodgConfig.EXTREME_MAXIMUM_XP, "rewards", 0, 100000, Effect.NEW_RUN);
        bool(SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY, "runtime", Effect.IDLE);
        bool(SaodgConfig.ENABLE_DEVELOPMENT_RUNS, "runtime", Effect.IDLE);
        add(SaodgConfig.PRESET, "integration", Kind.ENUM, Effect.IDLE, 0, 0, List.of("STANDALONE", "SAO_SERVER"));
        integer(SaodgConfig.MAX_PLAYERS, "runtime", 1, 4, Effect.IDLE);
        integer(SaodgConfig.MAX_CONCURRENT_RUNS, "runtime", 1, 4, Effect.IDLE);
        bool(SaodgConfig.ADMIN_WATCH_ENABLED, "runtime", Effect.LIVE);
        integer(SaodgConfig.LOBBY_TIMEOUT_TICKS, "runtime", 20, 72000, Effect.IDLE);
        integer(SaodgConfig.GENERATION_TIMEOUT_TICKS, "performance", 20, 72000, Effect.IDLE);
        integer(SaodgConfig.RECONNECT_WINDOW_TICKS, "runtime", 20, 72000, Effect.IDLE);
        integer(SaodgConfig.SETTLEMENT_STAY_TICKS, "runtime", 20, 72000, Effect.NEW_SCENE);
        integer(SaodgConfig.BLOCK_BUDGET, "performance", 128, 8192, Effect.LIVE);
        decimal(SaodgConfig.GENERATION_SLICE_MS, "performance", .1, 20, Effect.LIVE);
        decimal(SaodgConfig.BACKGROUND_GENERATION_SLICE_MS, "performance", .1, 20, Effect.LIVE);
        bool(SaodgConfig.BACKGROUND_PREGENERATION, "performance", Effect.LIVE);
        integer(SaodgConfig.BACKGROUND_BLOCK_BUDGET, "performance", 1, 8192, Effect.LIVE);
        integer(SaodgConfig.CLEANUP_BLOCK_BUDGET, "performance", 0, 8192, Effect.LIVE);
        integer(SaodgConfig.UI_SYNC_INTERVAL_TICKS, "performance", 2, 100, Effect.LIVE);
        bool(SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES, "runtime", Effect.IDLE);
        bool(SaodgConfig.CUSTOM_ENCOUNTER_SKILLS, "runtime", Effect.IDLE);
        bool(SaodgConfig.NATIVE_ENCOUNTER_MOBS, "runtime", Effect.IDLE);
        bool(SaodgConfig.ROOM_DISCOVERY_MESSAGES, "interaction", Effect.LIVE);
        integer(SaodgConfig.ENEMY_GLOW_DELAY_TICKS, "interaction", 0, 2400, Effect.NEW_SPAWN);
        integer(SaodgConfig.KEY_AUTO_PICKUP_TICKS, "interaction", 0, 1200, Effect.LIVE);
        decimal(SaodgConfig.KEY_PICKUP_RADIUS, "interaction", .5, 6, Effect.LIVE);
        integer(SaodgConfig.MATH_TALK_COOLDOWN_TICKS, "interaction", 1, 100, Effect.LIVE);
        decimal(SaodgConfig.MATH_INTERACTION_DISTANCE, "interaction", 2, 8, Effect.LIVE);
        integer(SaodgConfig.WAYPOINT_DURATION_TICKS, "interaction", 20, 1200, Effect.LIVE);
        bool(SaodgConfig.ENABLE_DEVELOPMENT_REWARDS, "rewards", Effect.NEW_RUN);
        bool(SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS, "rewards", Effect.NEW_RUN);
        integer(SaodgConfig.TRIAL_MAXIMUM_XP, "rewards", 0, 100000, Effect.NEW_RUN);
        integer(SaodgConfig.STANDARD_MAXIMUM_XP, "rewards", 0, 100000, Effect.NEW_RUN);
        integer(SaodgConfig.ELITE_MAXIMUM_XP, "rewards", 0, 100000, Effect.NEW_RUN);
        integer(SaodgConfig.CIRCUIT_BONUS_XP, "rewards", 0, 100000, Effect.NEW_RUN);
        integer(SaodgConfig.MATH_BONUS_XP, "rewards", 0, 100000, Effect.NEW_RUN);
        bool(SaodgConfig.RETURN_HUB_ENABLED, "return", Effect.IDLE);
        add(SaodgConfig.RETURN_HUB_DIMENSION, "return", Kind.DIMENSION, Effect.IDLE, 0, 0, List.of());
        decimal(SaodgConfig.RETURN_HUB_X, "return", -29999900, 29999900, Effect.IDLE);
        decimal(SaodgConfig.RETURN_HUB_Y, "return", -2048, 2048, Effect.IDLE);
        decimal(SaodgConfig.RETURN_HUB_Z, "return", -29999900, 29999900, Effect.IDLE);
        bool(SaodgConfig.ALLOW_LEGACY_KILL_OBJECTIVES, "integration", Effect.NEW_RUN);
        bool(SaodgConfig.REQUIRE_EXTERNAL_ASSET_FENCE_WITH_KUBEJS, "integration", Effect.IDLE);
    }
    private static void bool(ForgeConfigSpec.BooleanValue value, String group, Effect effect) { add(value, group, Kind.BOOLEAN, effect, 0, 0, List.of()); }
    private static void integer(ForgeConfigSpec.IntValue value, String group, int min, int max, Effect effect) { add(value, group, Kind.INTEGER, effect, min, max, List.of()); }
    private static void decimal(ForgeConfigSpec.DoubleValue value, String group, double min, double max, Effect effect) { add(value, group, Kind.DECIMAL, effect, min, max, List.of()); }
    private static void add(ForgeConfigSpec.ConfigValue<?> value, String group, Kind kind, Effect effect, double min, double max, List<String> choices) {
        var entry = new Entry(value, group, kind, effect, min, max, choices);
        if (ENTRIES.putIfAbsent(entry.key(), entry) != null) { throw new IllegalStateException("duplicate admin setting"); }
    }
    public static Collection<Entry> entries() { return List.copyOf(ENTRIES.values()); }
    public static Entry entry(String key) { return ENTRIES.get(key); }
    private AdminConfigCatalog() {}
}
