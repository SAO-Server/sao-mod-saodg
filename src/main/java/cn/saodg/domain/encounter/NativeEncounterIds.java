package cn.saodg.domain.encounter;

import java.util.List;
import java.util.Set;

/** Audited native roster; no wildcard namespaces or arbitrary entity factories. */
public final class NativeEncounterIds {
    public static final List<String> ORDINARY = List.of("mod_1cab0b39:green_goblin", "mod_1cab0b39:gray_goblin", "cataclysm:draugr",
            "mod_1cab0b39:goblin_guard", "mod_1cab0b39:enderling", "mod_1cab0b39:ender_crawler",
            "mod_1cab0b39:end_wraith", "mod_1cab0b39:skeleton_warrior",
            "mod_1cab0b39:goblin", "mod_1cab0b39:goblin_archer", "mod_1cab0b39:enderbruiser",
            "mod_1cab0b39:abyss_goblin", "mod_1cab0b39:skeleton_archer", "mod_1cab0b39:skeleton_mage");
    public static final List<String> MINIBOSSES = List.of("mod_1cab0b39:goblin_chieftain", "cataclysm:royal_draugr",
            "mod_1cab0b39:empowered_enderbruiser", "mod_1cab0b39:endermauler");
    public static final String FINAL_BOSS = "cataclysm:the_prowler";
    private static final Set<String> ALL = java.util.stream.Stream.concat(java.util.stream.Stream.concat(ORDINARY.stream(), MINIBOSSES.stream()),
            java.util.stream.Stream.of(FINAL_BOSS)).collect(java.util.stream.Collectors.toUnmodifiableSet());
    public static boolean approved(String id) { return id != null && ALL.contains(id); }
    public static String select(int room, int wave, int index, boolean miniboss) {
        var pool = miniboss ? MINIBOSSES : ORDINARY; return pool.get(Math.floorMod(room + wave + index, pool.size()));
    }
    private NativeEncounterIds() {}
}
