package cn.saodg.client.view;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Immutable, lossless client projection. No live NBT reference escapes, including unknown future fields. */
public final class UiData {
    private final CompoundTag value;

    public UiData(CompoundTag value) { this.value = value.copy(); }
    public boolean empty() { return value.isEmpty(); }
    public boolean has(String key) { return value.contains(key); }
    public Set<String> keys() { return Set.copyOf(value.getAllKeys()); }
    public String text(String key) { return value.getString(key); }
    public boolean flag(String key) { return value.getBoolean(key); }
    public int integer(String key) { return value.getInt(key); }
    public long number(String key) { return value.getLong(key); }
    public double decimal(String key) { return value.getDouble(key); }
    public UUID id(String key) { return value.hasUUID(key) ? value.getUUID(key) : new UUID(0, 0); }
    public int[] integers(String key) { return value.getIntArray(key).clone(); }
    public UiData child(String key) { return new UiData(value.getCompound(key)); }
    public List<UiData> rows(String key) {
        return value.getList(key, Tag.TAG_COMPOUND).stream().map(tag -> new UiData((CompoundTag) tag)).toList();
    }
    public List<String> strings(String key) { return value.getList(key, Tag.TAG_STRING).stream().map(Tag::getAsString).toList(); }
    /** Copy for existing map/puzzle/item helpers; mutating it cannot edit the cache or this model. */
    public CompoundTag copy() { return value.copy(); }
    @Override public boolean equals(Object other) { return other instanceof UiData data && value.equals(data.value); }
    @Override public int hashCode() { return value.hashCode(); }
}
