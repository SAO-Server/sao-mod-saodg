package cn.saodg.client;

import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.platform.forge.network.ClientAction;
import cn.saodg.platform.forge.network.StateUpdate;
import cn.saodg.platform.forge.network.StateProjection;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Client cache is a projection only; it never computes authoritative rewards or objectives. */
public final class ClientState {
    public static final UUID EMPTY = new UUID(0, 0);
    private static final StateProjection PROJECTION = new StateProjection();
    private static long sequence;
    private static long generation;
    /** Client observation epoch; also changes on pending requests and disconnect, independently of server revision. */
    public static long generation() { return generation; }
    private static long receivedAt;
    public static long receivedAt() { return receivedAt; }
    private static boolean resyncPending;
    private static final PendingUiAction PENDING = new PendingUiAction();
    public static boolean waiting() { return PENDING.waiting(); }
    public static String pendingKind() { return PENDING.kind(); }
    public static boolean timedOut() { return PENDING.timedOut(net.minecraft.Util.getMillis()); }
    public static CompoundTag data() { return PROJECTION.data(); }
    public static long revision() { return PROJECTION.revision(); }
    public static UUID uuid(CompoundTag tag, String key) { return tag.hasUUID(key) ? tag.getUUID(key) : EMPTY; }

    public static void accept(StateUpdate packet) {
        var result = PROJECTION.accept(packet);
        if (result == StateProjection.Result.GAP) {
            if (!resyncPending) { resyncPending = true; action(ClientAction.Kind.SNAPSHOT, EMPTY, 0, ""); } return;
        }
        if (result == StateProjection.Result.IGNORED) { return; }
        receivedAt = net.minecraft.Util.getMillis();
        DungeonNotifications.context(data().hasUUID("notification_context") ? data().getUUID("notification_context") : null);
        cn.saodg.client.view.UiMessages.context(data().hasUUID("notification_context") ? data().getUUID("notification_context") : null);
        resyncPending = false;
        PENDING.acknowledge(data().getLong("action_ack"));
        generation++;
        if (packet.open()) { Minecraft.getInstance().setScreen(data().getBoolean("open_reward_chest") ? new RewardChestScreen() : new DungeonScreen()); }
    }
    public static void action(ClientAction.Kind kind, UUID context, long expectedRevision, String choice) {
        if (Minecraft.getInstance().getConnection() == null) { return; }
        if (kind != ClientAction.Kind.SNAPSHOT && !PENDING.begin(sequence + 1, kind.name(), net.minecraft.Util.getMillis())) { return; }
        generation++;
        SaodgNetwork.request(new ClientAction(kind, context, Math.max(0, expectedRevision), ++sequence, choice));
    }
    public static void requestFull() { action(ClientAction.Kind.SNAPSHOT, EMPTY, 0, ""); }
    public static void clear() { PROJECTION.clear(); sequence = 0; receivedAt = 0; resyncPending = false; PENDING.clear(); generation++; cn.saodg.client.view.UiMessages.clear(); }
    public static String time(long ticks) {
        long seconds = Math.max(0, ticks) / 20; return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
    private ClientState() {}
}
