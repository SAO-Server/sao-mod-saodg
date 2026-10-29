package cn.saodg.platform.forge.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import java.util.List;
import java.util.UUID;

public record StateUpdate(UUID stream, long base, long revision, boolean full, boolean open, CompoundTag changed, List<String> removed) {
    public StateUpdate {
        changed = changed.copy(); removed = List.copyOf(removed);
        if (stream == null || revision < 1 || (full ? base != -1 : base < 0 || revision - 1 != base)
                || size(changed) > 256 * 1024 || removed.size() > 16
                || removed.stream().anyMatch(key -> key.isEmpty() || key.length() > 32)
                || new java.util.HashSet<>(removed).size() != removed.size()) { throw new IllegalArgumentException("invalid dungeon snapshot"); }
    }
    /** The first emitted revision is always a full snapshot, even without an explicit client request. */
    public static StateUpdate diff(UUID stream, long base, boolean full, boolean open, CompoundTag previous, CompoundTag current) {
        if (base < 0) { throw new IllegalArgumentException("invalid snapshot base"); }
        full |= base == 0;
        CompoundTag changed = new CompoundTag(); java.util.ArrayList<String> removed = new java.util.ArrayList<>();
        for (String key : current.getAllKeys()) {
            if (full || !java.util.Objects.equals(current.get(key), previous.get(key))) { changed.put(key, current.get(key).copy()); }
        }
        if (!full) { for (String key : previous.getAllKeys()) { if (!current.contains(key)) { removed.add(key); } } }
        if (!full && !open && changed.isEmpty() && removed.isEmpty()) { return null; }
        return new StateUpdate(stream, full ? -1 : base, Math.incrementExact(base), full, open, changed, removed);
    }
    public static StateUpdate decode(FriendlyByteBuf buffer) {
        UUID stream = buffer.readUUID(); long base = buffer.readVarLong(), revision = buffer.readVarLong();
        boolean full = buffer.readBoolean(), open = buffer.readBoolean(); CompoundTag data = buffer.readNbt();
        int count = buffer.readVarInt(); if (count < 0 || count > 16 || data == null) { throw new IllegalArgumentException("invalid snapshot list"); }
        java.util.ArrayList<String> removed = new java.util.ArrayList<>(); for (int i = 0; i < count; i++) { removed.add(buffer.readUtf(32)); }
        return new StateUpdate(stream, base, revision, full, open, data, removed);
    }
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUUID(stream); buffer.writeVarLong(base); buffer.writeVarLong(revision); buffer.writeBoolean(full); buffer.writeBoolean(open); buffer.writeNbt(changed);
        buffer.writeVarInt(removed.size()); removed.forEach(key -> buffer.writeUtf(key, 32));
    }
    public static int size(CompoundTag tag) {
        try {
            var bytes = new java.io.ByteArrayOutputStream(); net.minecraft.nbt.NbtIo.write(tag, new java.io.DataOutputStream(bytes)); return bytes.size();
        } catch (java.io.IOException error) { throw new IllegalArgumentException("snapshot encoding failed", error); }
    }
}
