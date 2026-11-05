package cn.saodg.platform.forge.network;

import net.minecraft.network.FriendlyByteBuf;
import java.util.UUID;

public record ClientAction(Kind kind, UUID context, long revision, long sequence, String choice) {
    public enum Kind { SNAPSHOT, CREATE, INVITE, DIFFICULTY, READY, START, BOSS_READY, LEAVE, CLAIM, ROOM_ACTION, REMOVE_MEMBER, ACCEPT_INVITE, DECLINE_INVITE, UNREADY }
    public ClientAction {
        if (kind == null || context == null || revision < 0 || sequence < 1 || choice == null || choice.length() > 64) { throw new IllegalArgumentException("invalid dungeon request"); }
    }
    public static ClientAction decode(FriendlyByteBuf buffer) { return new ClientAction(buffer.readEnum(Kind.class), buffer.readUUID(), buffer.readVarLong(), buffer.readVarLong(), buffer.readUtf(64)); }
    public void encode(FriendlyByteBuf buffer) { buffer.writeEnum(kind); buffer.writeUUID(context); buffer.writeVarLong(revision); buffer.writeVarLong(sequence); buffer.writeUtf(choice, 64); }
}
