package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.reward.RewardPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.util.UUID;
import java.util.Set;

/** A fixed native XP request. The native owner retains its level curve and caps. */
public final class NativeExperienceRecord {
    public enum State { WAITING_DEATH, READY, INTENT, APPLIED_UNCONFIRMED, CONFIRMED, CONFLICT, CANCELLED }
    public final UUID id, commit, run, enemy, encounter, player;
    public final int amount;
    public final String type, owner, name, fingerprint;
    public State state = State.WAITING_DEATH;
    public CompoundTag before = new CompoundTag();
    public String inventoryBefore = "";
    public int expectedXp;

    public NativeExperienceRecord(UUID id, UUID commit, UUID run, UUID enemy, UUID encounter, UUID player, int amount, String type, String owner, String name) {
        if (id == null || commit == null || run == null || enemy == null || encounter == null || player == null || amount < 1 || amount > maximumAmount(type)
                || type == null || !(type.matches("saodg:[a-z0-9_/.-]{1,128}") || cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(type) || cn.saodg.domain.encounter.NativeEncounterIds.approved(type)) || owner == null || !owner.matches("saodg:[a-z0-9_]{1,100}")
                || name == null || name.length() > 128) { throw new IllegalArgumentException("invalid native experience request"); }
        this.id = id; this.commit = commit; this.run = run; this.enemy = enemy; this.encounter = encounter; this.player = player;
        this.amount = amount; this.type = type; this.owner = owner; this.name = name;
        fingerprint = RewardPayload.sha256(run + "|" + enemy + "|" + encounter + "|" + player + "|" + amount + "|" + type + "|" + owner);
    }
    public static int maximumAmount(String type) {
        if (cn.saodg.domain.reward.CompletionExperience.TYPE.equals(type)) { return cn.saodg.domain.reward.CompletionExperience.MAXIMUM; }
        // Pinned SaoMonster constructor caps mobLevel at45; its native award is12+3*mobLevel.
        return type != null && type.startsWith("mod_1cab0b39:") && cn.saodg.domain.encounter.NativeEncounterIds.approved(type) ? 147 : 120;
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", id); tag.putUUID("commit", commit);
        tag.putUUID("run", run); tag.putUUID("enemy", enemy); tag.putUUID("encounter", encounter); tag.putUUID("player", player);
        tag.putInt("amount", amount); tag.putString("type", type); tag.putString("owner", owner); tag.putString("name", name);
        tag.putString("fingerprint", fingerprint); tag.putString("state", state.name()); tag.put("before", before.copy());
        tag.putString("inventory_before", inventoryBefore); tag.putInt("expected_xp", expectedXp); return tag;
    }
    public static NativeExperienceRecord load(CompoundTag tag) throws IOException {
        try {
            if (tag == null || !tag.contains("schema", Tag.TAG_INT) || tag.getInt("schema") != 1) { throw new IllegalArgumentException("unknown native XP schema"); }
            if (!Set.of("schema", "id", "commit", "run", "enemy", "encounter", "player", "amount", "type", "owner", "name", "fingerprint", "state", "before", "inventory_before", "expected_xp").containsAll(tag.getAllKeys())) { throw new IllegalArgumentException("unknown native XP fields"); }
            for (String key : new String[] {"id", "commit", "run", "enemy", "encounter", "player"}) { if (!tag.hasUUID(key)) { throw new IllegalArgumentException("missing native XP identity"); } }
            for (String key : new String[] {"amount", "expected_xp"}) { if (!tag.contains(key, Tag.TAG_INT)) { throw new IllegalArgumentException("invalid native XP integer"); } }
            for (String key : new String[] {"type", "owner", "name", "fingerprint", "state", "inventory_before"}) { if (!tag.contains(key, Tag.TAG_STRING)) { throw new IllegalArgumentException("invalid native XP string"); } }
            if (!tag.contains("before", Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("invalid native XP baseline"); }
            var before = tag.getCompound("before");
            if (!Set.of("xp", "saoXpCurveVersion", "saoXpBeforeCurveV2").containsAll(before.getAllKeys())
                    || before.getAllKeys().stream().anyMatch(key -> !before.contains(key, Tag.TAG_INT))) { throw new IllegalArgumentException("unknown/oversized native XP projection"); }
            var entry = new NativeExperienceRecord(tag.getUUID("id"), tag.getUUID("commit"), tag.getUUID("run"), tag.getUUID("enemy"), tag.getUUID("encounter"),
                    tag.getUUID("player"), tag.getInt("amount"), tag.getString("type"), tag.getString("owner"), tag.getString("name"));
            if (!entry.fingerprint.equals(tag.getString("fingerprint"))) { throw new IllegalArgumentException("native XP fingerprint mismatch"); }
            entry.state = State.valueOf(tag.getString("state")); entry.before = tag.getCompound("before").copy();
            entry.inventoryBefore = tag.getString("inventory_before"); entry.expectedXp = tag.getInt("expected_xp");
            boolean attempted = entry.state == State.INTENT || entry.state == State.APPLIED_UNCONFIRMED || entry.state == State.CONFIRMED
                    || entry.state == State.CONFLICT && !entry.before.isEmpty();
            if (attempted && (entry.before.isEmpty() || !hash(entry.inventoryBefore) || entry.expectedXp < 0)
                    || !attempted && (!entry.before.isEmpty() || !entry.inventoryBefore.isEmpty() || entry.expectedXp != 0)) { throw new IllegalArgumentException("inconsistent native XP baseline/state"); }
            if (attempted && (!entry.before.contains("xp", Tag.TAG_INT) || entry.before.getInt("xp") < 0 || entry.expectedXp < entry.before.getInt("xp"))) { throw new IllegalArgumentException("invalid native XP baseline projection"); }
            return entry;
        } catch (RuntimeException error) { throw new IOException("native XP record corrupt; original preserved", error); }
    }
    public static boolean hash(String value) { return value != null && value.matches("[a-f0-9]{64}"); }
}
