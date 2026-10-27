package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.reward.RewardPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** One physical origin can authorize only one sealed inventory return. Confirmed records remain tombstones. */
public final class ItemReturnRecord {
    public enum State { ESCROWED, INTENT, APPLIED_UNCONFIRMED, CONFIRMED, CONFLICT }
    public final UUID id, origin, run, nonce, parent, owner, recipient, commit;
    public final String type, capabilities, itemHash, initialItemHash, fingerprint;
    private CompoundTag item;
    public State state = State.ESCROWED;
    public String beforeHash = "", afterHash = "";
    public ItemReturnRecord(UUID origin, UUID run, UUID nonce, UUID parent, UUID owner, UUID recipient, String type, String capabilities, CompoundTag item, String initialItemHash) {
        this(identity(origin, run, nonce), origin, run, nonce, parent, owner, recipient, UUID.randomUUID(), type, capabilities,
                RewardPayload.sha256(RewardCodec.canonical(item)), initialItemHash, item);
    }
    private ItemReturnRecord(UUID id, UUID origin, UUID run, UUID nonce, UUID parent, UUID owner, UUID recipient, UUID commit, String type,
                             String capabilities, String itemHash, String initialItemHash, CompoundTag item) {
        if (id == null || origin == null || run == null || nonce == null || parent == null || owner == null || recipient == null || commit == null || !id.equals(identity(origin, run, nonce))
                || type == null || !type.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+") || !hash(capabilities) || !hash(itemHash)
                || initialItemHash == null || !initialItemHash.isEmpty() && !hash(initialItemHash)) { throw new IllegalArgumentException("invalid return identity"); }
        this.id = id; this.origin = origin; this.run = run; this.nonce = nonce; this.parent = parent; this.owner = owner; this.recipient = recipient; this.commit = commit;
        this.type = type; this.capabilities = capabilities; this.itemHash = itemHash; this.initialItemHash = initialItemHash; this.item = item.copy();
        fingerprint = RewardPayload.sha256(RewardCodec.canonical(identityTag()));
    }
    private static UUID identity(UUID origin, UUID run, UUID nonce) { return UUID.nameUUIDFromBytes(("saodg:item_return:v1|" + origin + "|" + run + "|" + nonce).getBytes(StandardCharsets.UTF_8)); }
    public static boolean hash(String value) { return value != null && value.matches("[0-9a-f]{64}"); }
    public CompoundTag item() { return item.copy(); }
    public void forgetPayload() { if (state != State.CONFIRMED) { throw new IllegalStateException("return not confirmed"); } item = new CompoundTag(); }
    public void restorePayload(CompoundTag payload) { item = payload.copy(); }
    private CompoundTag identityTag() {
        CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", id); tag.putUUID("origin", origin); tag.putUUID("run", run); tag.putUUID("nonce", nonce);
        tag.putUUID("parent", parent); tag.putUUID("owner", owner); tag.putUUID("recipient", recipient); tag.putUUID("commit", commit); tag.putString("type", type); tag.putString("caps", capabilities);
        tag.putString("item_hash", itemHash); tag.putString("initial_item_hash", initialItemHash); return tag;
    }
    public CompoundTag save() {
        CompoundTag tag = identityTag(); tag.putString("fingerprint", fingerprint); tag.putString("state", state.name());
        tag.putString("before", beforeHash); tag.putString("after", afterHash); if (!item.isEmpty()) { tag.put("item", item.copy()); } return tag;
    }
    public static ItemReturnRecord load(CompoundTag tag) throws IOException {
        try {
            for (String key : new String[] {"id", "origin", "run", "nonce", "parent", "owner", "recipient", "commit"}) { if (!tag.hasUUID(key)) { throw new IllegalArgumentException("missing return UUID"); } }
            if (tag.getInt("schema") != 1) { throw new IllegalArgumentException("unknown return schema"); }
            var state = State.valueOf(tag.getString("state"));
            CompoundTag item = tag.getCompound("item");
            if (state != State.CONFIRMED || tag.contains("item")) { validatePayload(item, tag.getString("item_hash")); }
            var record = new ItemReturnRecord(tag.getUUID("id"), tag.getUUID("origin"), tag.getUUID("run"), tag.getUUID("nonce"), tag.getUUID("parent"), tag.getUUID("owner"), tag.getUUID("recipient"),
                    tag.getUUID("commit"), tag.getString("type"), tag.getString("caps"), tag.getString("item_hash"), tag.getString("initial_item_hash"), item);
            if (!record.fingerprint.equals(tag.getString("fingerprint"))) { throw new IllegalArgumentException("return fingerprint mismatch"); }
            record.state = state; record.beforeHash = tag.getString("before"); record.afterHash = tag.getString("after");
            boolean empty = record.beforeHash.isEmpty() && record.afterHash.isEmpty();
            if ((state == State.INTENT || state == State.APPLIED_UNCONFIRMED || state == State.CONFIRMED || !empty)
                    && (!hash(record.beforeHash) || !hash(record.afterHash))) { throw new IllegalArgumentException("missing return asset snapshots"); }
            return record;
        } catch (RuntimeException error) { throw new IOException("corrupt item return preserved", error); }
    }
    public static void validatePayload(CompoundTag item, String hash) {
        if (!item.contains("id", Tag.TAG_STRING) || !item.getString("id").matches("[a-z0-9_.-]+:[a-z0-9_/.-]+") || !item.contains("Count", Tag.TAG_BYTE)
                || item.getByte("Count") != 1 || RewardCodec.canonical(item).length() > 65536 || !RewardPayload.sha256(RewardCodec.canonical(item)).equals(hash)) {
            throw new IllegalArgumentException("invalid sealed return payload");
        }
    }
}
