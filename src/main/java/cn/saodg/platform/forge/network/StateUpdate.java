package cn.saodg.platform.forge.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import java.util.List;
import java.util.UUID;

public record StateUpdate(UUID stream, long base, long revision, boolean full, boolean open, CompoundTag changed, List<String> removed) {
    public StateUpdate {
        changed = changed.copy(); removed = List.copyOf(removed);
        if (stream == null || base < -1 || revision < 1 || size(changed) > 256 * 1024 || removed.size() > 16) { throw new IllegalArgumentException("invalid dungeon snapshot"); }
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
