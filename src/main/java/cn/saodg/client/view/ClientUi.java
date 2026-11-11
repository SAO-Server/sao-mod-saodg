package cn.saodg.client.view;

import cn.saodg.client.ClientState;
import net.minecraft.client.Minecraft;

/** Shared read/update entry point. No dependency on the interface mod and no duplicate packet sender. */
public final class ClientUi {
    public static UiModels.State read() {
        return new UiModels.State(new UiData(ClientState.data()), ClientState.revision(), ClientState.receivedAt(),
                ClientState.generation(), ClientState.waiting(), ClientState.timedOut(), ClientState.pendingKind(),
                UiPreferences.read(), UiMessages.read());
    }
    public enum Command { SECRETS, EVENT }
    /** The existing server commands remain authoritative; no optimistic clue/event completion. */
    public static boolean command(Command command) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.getConnection() == null) { return false; }
        client.player.connection.sendCommand(command == Command.SECRETS ? "saodg secrets" : "saodg event"); return true;
    }
    private ClientUi() {}
}
