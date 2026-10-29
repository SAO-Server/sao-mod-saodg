package cn.saodg.domain.encounter;

import java.util.List;
import java.util.Set;

/** Explicit first integration roster; no wildcard namespaces or arbitrary entity factories. */
public final class NativeEncounterIds {
    public static final List<String> ORDINARY = List.of("mod_1cab0b39:green_goblin", "mod_1cab0b39:gray_goblin", "cataclysm:draugr");
    public static final List<String> MINIBOSSES = List.of("mod_1cab0b39:goblin_chieftain", "cataclysm:royal_draugr");
    public static final String FINAL_BOSS = "cataclysm:the_prowler";
    private static final Set<String> ALL = Set.of(ORDINARY.get(0), ORDINARY.get(1), ORDINARY.get(2), MINIBOSSES.get(0), MINIBOSSES.get(1), FINAL_BOSS);
    public static boolean approved(String id) { return id != null && ALL.contains(id); }
    public static String select(int room, int wave, int index, boolean miniboss) {
        var pool = miniboss ? MINIBOSSES : ORDINARY; return pool.get(Math.floorMod(room + wave + index, pool.size()));
    }
    private NativeEncounterIds() {}
}
