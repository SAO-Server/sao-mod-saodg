package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.reward.*;
import net.minecraft.nbt.*;

import java.io.IOException;
import java.util.*;

public final class RewardCodec {
    public static CompoundTag payload(RewardPayload payload) {
        CompoundTag tag = new CompoundTag(); tag.putString("version", payload.version()); tag.putString("choice", payload.choice());
        tag.putLong("dungeon_xp", payload.dungeonXp()); tag.putLong("kol_delta", payload.kolDelta()); tag.putString("hash", payload.hash());
        if (payload.hasBoundMaterials()) { tag.putInt("schema", 2); }
        ListTag items = new ListTag();
        for (var item : payload.items()) {
            CompoundTag entry = new CompoundTag(); entry.putString("item", item.id()); entry.putInt("count", item.count()); entry.putString("tag", item.tag()); items.add(entry);
            if (item.boundTo() != null) { entry.putUUID("bound_to", item.boundTo()); }
        }
        tag.put("items", items); return tag;
    }
    public static RewardPayload payload(CompoundTag tag) throws IOException {
        try {
            int schema = tag.contains("schema") ? tag.getInt("schema") : 1;
            if (tag.contains("schema") && !tag.contains("schema", Tag.TAG_INT) || schema != 1 && schema != 2) { throw new IOException("unknown reward payload schema"); }
            List<RewardPayload.Item> items = new ArrayList<>();
            requireList(tag, "items");
            for (Tag value : tag.getList("items", Tag.TAG_COMPOUND)) {
                CompoundTag entry = (CompoundTag) value;
                if (entry.contains("bound_to") && (schema != 2 || !entry.hasUUID("bound_to"))) { throw new IOException("invalid bound reward recipient"); }
                items.add(new RewardPayload.Item(entry.getString("item"), entry.getInt("count"), entry.getString("tag"), entry.hasUUID("bound_to") ? entry.getUUID("bound_to") : null));
            }
            RewardPayload payload = new RewardPayload(tag.getString("version"), tag.getString("choice"), items, tag.getLong("dungeon_xp"), tag.getLong("kol_delta"));
            if (schema == 2 && !payload.hasBoundMaterials()) { throw new IOException("bound payload has no bound items"); }
            if (!payload.hash().equals(tag.getString("hash"))) { throw new IOException("reward payload hash mismatch"); }
            return payload;
        } catch (RuntimeException error) { throw new IOException("corrupt reward payload", error); }
    }
    public static CompoundTag operation(RewardOperation operation) {
        CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", operation.id()); tag.putUUID("run", operation.runId());
        tag.putUUID("player", operation.playerId()); tag.putString("kind", operation.kind().name()); tag.putString("state", operation.state().name());
        tag.putString("selected", operation.selected()); tag.putLong("revision", operation.revision());
        tag.putString("port", operation.transactionPort());
        ListTag choices = new ListTag(); operation.choices().values().stream().sorted(Comparator.comparing(RewardPayload::choice)).forEach(p -> choices.add(payload(p)));
        tag.put("choices", choices); return tag;
    }
    public static RewardOperation operation(CompoundTag tag) throws IOException {
        try {
            if (tag.getInt("schema") != 1) { throw new IOException("unknown reward schema"); }
            Map<String, RewardPayload> choices = new LinkedHashMap<>(); requireList(tag, "choices");
            for (Tag value : tag.getList("choices", Tag.TAG_COMPOUND)) {
                var payload = payload((CompoundTag) value);
                if (choices.put(payload.choice(), payload) != null) { throw new IOException("duplicate reward choice"); }
            }
            return new RewardOperation(tag.getUUID("id"), tag.getUUID("run"), tag.getUUID("player"), RewardOperation.Kind.valueOf(tag.getString("kind")),
                    choices, RewardOperation.State.valueOf(tag.getString("state")), tag.getString("selected"), tag.getLong("revision"),
                    tag.contains("port", Tag.TAG_STRING) ? tag.getString("port") : "saodg:native");
        } catch (RuntimeException error) { throw new IOException("corrupt reward operation", error); }
    }
    public static CompoundTag fact(ConfirmedFact fact) {
        CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", fact.id()); tag.putString("type", fact.type());
        tag.putUUID("run", fact.runId()); tag.putUUID("player", fact.playerId()); tag.putBoolean("acknowledged", fact.acknowledged()); tag.putInt("attempts", fact.attempts());
        CompoundTag data = new CompoundTag(); fact.data().forEach(data::putString); tag.put("data", data); return tag;
    }
    public static ConfirmedFact fact(CompoundTag tag) throws IOException {
        try {
            if (tag.getInt("schema") != 1) { throw new IOException("unknown outbox schema"); }
            Map<String, String> data = new HashMap<>(); CompoundTag values = tag.getCompound("data");
            for (String key : values.getAllKeys()) { if (!values.contains(key, Tag.TAG_STRING)) { throw new IOException("invalid fact attribute"); } data.put(key, values.getString(key)); }
            return new ConfirmedFact(tag.getUUID("id"), tag.getString("type"), tag.getUUID("run"), tag.getUUID("player"), data, tag.getBoolean("acknowledged"), tag.getInt("attempts"));
        } catch (RuntimeException error) { throw new IOException("corrupt outbox fact", error); }
    }
    public static void requireList(CompoundTag tag, String key) throws IOException {
        if (!tag.contains(key, Tag.TAG_LIST) || (!((ListTag) tag.get(key)).isEmpty() && ((ListTag) tag.get(key)).getElementType() != Tag.TAG_COMPOUND)) {
            throw new IOException("invalid reward list: " + key);
        }
    }
    public static String canonical(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            List<String> entries = new ArrayList<>();
            for (String key : new TreeSet<>(compound.getAllKeys())) { entries.add(StringTag.quoteAndEscape(key) + ":" + canonical(compound.get(key))); }
            return "{" + String.join(",", entries) + "}";
        }
        if (tag instanceof ListTag list) { return "[" + String.join(",", list.stream().map(RewardCodec::canonical).toList()) + "]"; }
        return tag.toString();
    }
    private RewardCodec() {}
}
