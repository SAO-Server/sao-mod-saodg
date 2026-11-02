package cn.saodg.domain.encounter;

import java.util.List;
import java.util.Random;

/** Bounded, reproducible wave draws; the final boss never participates in random selection. */
public final class RoomEnemyRoster {
    public static final List<String> VANILLA = List.of("minecraft:zombie", "minecraft:husk", "minecraft:spider", "minecraft:vindicator");
    public static final List<String> CONSTRUCTS = List.of("saodg:ruins_enemy", "saodg:ruins_duelist", "saodg:ruins_channeler");
    public static final List<String> LARGE = List.of("saodg:ruins_warden", "saodg:end_golem");
    public static final List<String> SUPPORT = List.of("saodg:ruins_archer", "saodg:ruins_brute");

    public static Random random(long seed, int room, int wave) {
        return new Random(seed ^ (room * 0x9E3779B97F4A7C15L) ^ (wave * 0xD1B54A32D192ED03L));
    }

    public static String select(Random random, boolean nativeEntities, boolean vanilla, boolean miniboss) {
        var pool = nativeEntities ? miniboss ? NativeEncounterIds.MINIBOSSES : NativeEncounterIds.ORDINARY
                : vanilla ? VANILLA : CONSTRUCTS;
        return pool.get(random.nextInt(pool.size()));
    }

    private RoomEnemyRoster() {}
}
