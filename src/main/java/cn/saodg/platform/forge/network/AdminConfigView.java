package cn.saodg.platform.forge.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

public record AdminConfigView(long request, boolean open, CompoundTag data) {
    public AdminConfigView {
        if (request < 0 || data == null || StateUpdate.size(data) > 32768) { throw new IllegalArgumentException("invalid admin snapshot"); }
        data = data.copy();
    }
    @Override public CompoundTag data() { return data.copy(); }
    public void encode(FriendlyByteBuf buffer) { buffer.writeVarLong(request); buffer.writeBoolean(open); buffer.writeNbt(data); }
    public static AdminConfigView decode(FriendlyByteBuf buffer) { return new AdminConfigView(buffer.readVarLong(), buffer.readBoolean(), buffer.readNbt()); }
}
