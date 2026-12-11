package cn.saodg.domain.encounter;

import java.util.List;
import java.util.Set;

/** Audited native roster; no wildcard namespaces or arbitrary entity factories. */
public final class NativeEncounterIds {
    public static final List<String> ORDINARY = List.of("sao_core:green_goblin", "sao_core:gray_goblin", "cataclysm:draugr",
            "sao_core:goblin_guard", "sao_core:enderling", "sao_core:ender_crawler",
            "sao_core:end_wraith", "sao_core:skeleton_warrior",
            "sao_core:goblin", "sao_core:goblin_archer", "sao_core:enderbruiser",
            "sao_core:abyss_goblin", "sao_core:skeleton_archer", "sao_core:skeleton_mage");
    public static final List<String> MINIBOSSES = List.of("sao_core:goblin_chieftain", "cataclysm:royal_draugr",
            "sao_core:empowered_enderbruiser", "sao_core:endermauler");
    public static final String FINAL_BOSS = "cataclysm:the_prowler";
    private static final Set<String> ALL = java.util.stream.Stream.concat(java.util.stream.Stream.concat(ORDINARY.stream(), MINIBOSSES.stream()),
            java.util.stream.Stream.of(FINAL_BOSS)).collect(java.util.stream.Collectors.toUnmodifiableSet());
    public static boolean approved(String id) { return id != null && ALL.contains(id); }
    public static String select(int room, int wave, int index, boolean miniboss) {
        var pool = miniboss ? MINIBOSSES : ORDINARY; return pool.get(Math.floorMod(room + wave + index, pool.size()));
    }
    private NativeEncounterIds() {}
}
