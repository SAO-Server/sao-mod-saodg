package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.run.RunPhase;
import cn.saodg.domain.run.RunReview;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Compact informational schema, deliberately separate from completion/reward records. */
public final class RunReviewCodec {
    public static CompoundTag encode(RunReview review) {
        var tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", review.id()); tag.putString("dungeon", review.dungeon());
        tag.putString("difficulty", review.difficulty()); tag.putString("outcome", review.outcome().name()); tag.putString("phase", review.phase().name());
        tag.putString("reason", review.reason()); tag.putLong("elapsed", review.elapsed()); tag.putInt("deaths", review.deaths()); tag.putLong("history_sequence", review.sequence());
        tag.putInt("participation_version", review.participationVersion());
        var progress = new CompoundTag(); var p = review.progress(); progress.putBoolean("known", p.known());
        progress.putInt("combat", p.combat()); progress.putInt("combat_total", p.combatTotal()); progress.putInt("puzzles", p.puzzles()); progress.putInt("puzzle_total", p.puzzleTotal());
        progress.putInt("secrets", p.secrets()); progress.putInt("secret_total", p.secretTotal()); progress.putInt("discovered", p.discovered()); progress.putInt("rooms", p.rooms()); tag.put("progress", progress);
        var members = new ListTag();
        review.members().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var member = new CompoundTag(); member.putUUID("id", entry.getKey()); member.putLong("present", entry.getValue().present()); member.putInt("actions", entry.getValue().actions()); members.add(member);
        });
        tag.put("members", members); return tag;
    }
    public static RunReview decode(CompoundTag tag) throws IOException {
        try {
            keys(tag, Set.of("schema", "id", "dungeon", "difficulty", "outcome", "phase", "reason", "elapsed", "deaths", "history_sequence", "participation_version", "progress", "members"));
            if (integer(tag, "schema") != 1 || !tag.hasUUID("id")) { throw new IllegalArgumentException("unsupported review schema/identity"); }
            typed(tag, "progress", Tag.TAG_COMPOUND); var p = tag.getCompound("progress");
            keys(p, Set.of("known", "combat", "combat_total", "puzzles", "puzzle_total", "secrets", "secret_total", "discovered", "rooms"));
            typed(p, "known", Tag.TAG_BYTE); if (p.getByte("known") != 0 && p.getByte("known") != 1) { throw new IllegalArgumentException("invalid progress known flag"); }
            var progress = new RunReview.Progress(p.getBoolean("known"), integer(p, "combat"), integer(p, "combat_total"), integer(p, "puzzles"), integer(p, "puzzle_total"),
                    integer(p, "secrets"), integer(p, "secret_total"), integer(p, "discovered"), integer(p, "rooms"));
            typed(tag, "members", Tag.TAG_LIST); var roster = (ListTag) tag.get("members");
            if (roster.isEmpty() || roster.size() > 4 || roster.getElementType() != Tag.TAG_COMPOUND) { throw new IllegalArgumentException("invalid review roster"); }
            Map<UUID, RunReview.Member> members = new HashMap<>();
            for (Tag value : roster) {
                var member = (CompoundTag) value; keys(member, Set.of("id", "present", "actions"));
                if (!member.hasUUID("id") || members.put(member.getUUID("id"), new RunReview.Member(longValue(member, "present"), integer(member, "actions"))) != null) { throw new IllegalArgumentException("invalid/duplicate review member"); }
            }
            return new RunReview(tag.getUUID("id"), string(tag, "dungeon"), string(tag, "difficulty"), RunReview.Outcome.valueOf(string(tag, "outcome")),
                    RunPhase.valueOf(string(tag, "phase")), string(tag, "reason"), longValue(tag, "elapsed"), integer(tag, "deaths"), longValue(tag, "history_sequence"), progress, integer(tag, "participation_version"), members);
        } catch (RuntimeException error) { throw new IOException("corrupt run review preserved", error); }
    }
    public static void validateLedger(CompoundTag state) throws IOException {
        if (!state.contains("run_reviews")) { return; }
        if (!state.contains("run_reviews", Tag.TAG_LIST)) { throw new IOException("invalid review ledger type"); }
        var list = (ListTag) state.get("run_reviews");
        if (list.size() > 10000 || !list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND) { throw new IOException("invalid review ledger capacity/type"); }
        var ids = new java.util.HashSet<UUID>();
        for (var value : list) { if (!ids.add(decode((CompoundTag) value).id())) { throw new IOException("duplicate run review identity"); } }
    }
    private static void keys(CompoundTag tag, Set<String> keys) { if (!tag.getAllKeys().equals(keys)) { throw new IllegalArgumentException("missing/unknown review fields"); } }
    private static void typed(CompoundTag tag, String key, int type) { if (!tag.contains(key, type)) { throw new IllegalArgumentException("wrong review field type: " + key); } }
    private static int integer(CompoundTag tag, String key) { typed(tag, key, Tag.TAG_INT); return tag.getInt(key); }
    private static long longValue(CompoundTag tag, String key) { typed(tag, key, Tag.TAG_LONG); return tag.getLong(key); }
    private static String string(CompoundTag tag, String key) { typed(tag, key, Tag.TAG_STRING); return tag.getString(key); }
    private RunReviewCodec() {}
}
