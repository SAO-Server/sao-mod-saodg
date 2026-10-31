package cn.saodg.platform.forge.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/** Server-selected audience and run identity travel together, ahead of the next periodic snapshot. */
public record DungeonNotice(UUID run, Component message) {
    public DungeonNotice {
        java.util.Objects.requireNonNull(run);
        message = java.util.Objects.requireNonNull(message).copy();
    }

    public void encode(FriendlyByteBuf buffer) { buffer.writeUUID(run); buffer.writeComponent(message); }
    public static DungeonNotice decode(FriendlyByteBuf buffer) { return new DungeonNotice(buffer.readUUID(), buffer.readComponent()); }
}
