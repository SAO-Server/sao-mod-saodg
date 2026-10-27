package cn.saodg.client;

import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.platform.forge.network.ClientAction;
import cn.saodg.platform.forge.network.StateUpdate;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Client cache is a projection only; it never computes authoritative rewards or objectives. */
public final class ClientState {
    public static final UUID EMPTY = new UUID(0, 0);
    private static CompoundTag state = new CompoundTag();
    private static UUID stream = EMPTY;
    private static long revision;
    private static long sequence;
    private static boolean resyncPending;
    public static CompoundTag data() { return state; }
    public static long revision() { return revision; }
    public static UUID uuid(CompoundTag tag, String key) { return tag.hasUUID(key) ? tag.getUUID(key) : EMPTY; }

    public static void accept(StateUpdate packet) {
        if (!packet.full() && (!stream.equals(packet.stream()) || packet.base() != revision)) {
            if (!resyncPending) { resyncPending = true; action(ClientAction.Kind.SNAPSHOT, EMPTY, 0, ""); } return;
        }
        if (stream.equals(packet.stream()) && packet.revision() <= revision) { return; }
        if (packet.full()) { state = new CompoundTag(); stream = packet.stream(); }
        packet.removed().forEach(state::remove);
        for (String key : packet.changed().getAllKeys()) { state.put(key, packet.changed().get(key).copy()); }
        revision = packet.revision(); resyncPending = false;
        if (packet.open()) { Minecraft.getInstance().setScreen(new DungeonScreen()); }
    }
    public static void action(ClientAction.Kind kind, UUID context, long expectedRevision, String choice) {
        if (Minecraft.getInstance().getConnection() == null) { return; }
        SaodgNetwork.request(new ClientAction(kind, context, Math.max(0, expectedRevision), ++sequence, choice));
    }
    public static void requestFull() { action(ClientAction.Kind.SNAPSHOT, EMPTY, 0, ""); }
    public static void clear() { state = new CompoundTag(); stream = EMPTY; revision = 0; sequence = 0; resyncPending = false; }
    public static String time(long ticks) {
        long seconds = Math.max(0, ticks) / 20; return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
    private ClientState() {}
}
