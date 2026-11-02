package cn.saodg.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.UUID;

/** Presentation decisions use only the player's server projection; they never create rewards or actions. */
public final class DungeonMenuContext {
    private static final UUID EMPTY = new UUID(0, 0);
    public enum Tab { GUIDE, LOBBY, MAP, ROOM, REWARDS, RESULTS }
    public static final java.util.List<Tab> NAVIGATION = java.util.List.of(Tab.LOBBY, Tab.MAP, Tab.REWARDS);
    public static Tab section(Tab tab) {
        return switch (tab) { case ROOM -> Tab.MAP; case RESULTS -> Tab.REWARDS; case GUIDE -> Tab.LOBBY; default -> tab; };
    }

    /** Follow entry/return only on activity pages; never steal a reward or report being read. */
    public static Tab followActivity(Tab current, UUID previousRun, CompoundTag root) {
        var run = root.getCompound("run");
        var nextRun = run.hasUUID("id") ? run.getUUID("id") : EMPTY;
        if (previousRun.equals(nextRun)) { return current; }
        if (!nextRun.equals(EMPTY) && current == Tab.LOBBY) {
            return Tab.MAP;
        }
        if (!previousRun.equals(EMPTY) && nextRun.equals(EMPTY)
                && (current == Tab.ROOM || current == Tab.MAP)) {
            return Tab.LOBBY;
        }
        return current;
    }

    public static Tab initialTab(CompoundTag root) {
        if (root.getBoolean("open_guide")) { return Tab.GUIDE; }
        if (root.getBoolean("focus_current_run") && root.getCompound("run").getString("phase").equals("SETTLING")
                && currentOfferIndex(root) < 0 && currentResultIndex(root) >= 0) { return Tab.RESULTS; }
        if (root.getBoolean("open_rewards")) { return Tab.REWARDS; }
        if (root.getBoolean("open_party") || root.contains("invitation")) { return Tab.LOBBY; }
        var run = root.getCompound("run");
        if (!run.isEmpty()) {
            if (run.getBoolean("read_only")) { return Tab.MAP; }
            if (run.getString("phase").equals("SETTLING")) {
                return currentOfferIndex(root) >= 0 ? Tab.REWARDS : currentResultIndex(root) >= 0 ? Tab.RESULTS : Tab.REWARDS;
            }
            return Tab.MAP;
        }
        return Tab.LOBBY;
    }

    public static int currentOfferIndex(CompoundTag root) { return matching(root, "rewards", "run"); }
    public static int currentResultIndex(CompoundTag root) { return matching(root, "results", "id"); }
    private static int matching(CompoundTag root, String list, String field) {
        var run = root.getCompound("run"); if (!run.hasUUID("id")) { return -1; }
        var entries = root.getList(list, Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            if (entry.hasUUID(field) && run.getUUID("id").equals(entry.getUUID(field))) { return i; }
        }
        return -1;
    }
    private DungeonMenuContext() {}
}
