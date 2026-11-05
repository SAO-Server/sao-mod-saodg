package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.client.PendingUiAction;
import cn.saodg.platform.forge.network.ClientAction;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraftforge.gametest.*;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_sync")
@PrefixGameTestTemplate(false)
public final class UiRefreshRecoveryGameTest {
    @GameTest(template = "empty", batch = "refresh_recovery")
    public static void refreshResolvesMissingAndAppliedRequestsWithoutReplayingEither(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        try {
            var lobby = runtime.createLobby(actor.player(), "trial"); runtime.confirm(actor.player(), lobby.revision(), true);
            var pending = new PendingUiAction(); pending.begin(1, "UNREADY", 0);
            var dropped = new ClientAction(ClientAction.Kind.UNREADY, lobby.id(), lobby.revision(), 1, "");
            helper.assertTrue(pending.timedOut(10000), "A missing request must remain pending until the server reconciles it");
            runtime.ui().action(actor.player(), new ClientAction(ClientAction.Kind.SNAPSHOT, new UUID(0, 0), 0, 2, ""));
            pending.acknowledge(ack(runtime, actor.player().getUUID()));
            helper.assertTrue(!pending.waiting(), "A fresh full refresh must release a request that never reached the server");
            helper.assertTrue(runtime.lobbyFor(actor.player().getUUID()).ready().contains(actor.player().getUUID()), "Refresh must not retry the missing cancellation");
            runtime.ui().action(actor.player(), dropped);
            helper.assertTrue(runtime.lobbyFor(actor.player().getUUID()).ready().contains(actor.player().getUUID()), "A late pre-refresh mutation must remain rejected");

            pending.begin(3, "UNREADY", 11000);
            runtime.ui().action(actor.player(), new ClientAction(ClientAction.Kind.UNREADY, lobby.id(), lobby.revision(), 3, ""));
            helper.assertTrue(runtime.lobbyFor(actor.player().getUUID()).ready().isEmpty(), "A new explicit cancellation must execute normally after recovery");
            // Its response is lost: the client still waits, then asks for authoritative state again.
            runtime.ui().action(actor.player(), new ClientAction(ClientAction.Kind.SNAPSHOT, new UUID(0, 0), 0, 4, ""));
            pending.acknowledge(ack(runtime, actor.player().getUUID()));
            helper.assertTrue(!pending.waiting() && runtime.lobbyFor(actor.player().getUUID()).ready().isEmpty(), "An applied mutation must reconcile without being repeated or undone");
            runtime.ui().action(actor.player(), new ClientAction(ClientAction.Kind.SNAPSHOT, new UUID(0, 0), 0, 2, ""));
            helper.assertTrue(ack(runtime, actor.player().getUUID()) == 4, "An older refresh cannot roll acknowledgement backward");
            helper.succeed();
        } finally {
            if (runtime.lobbyFor(actor.player().getUUID()) != null) { runtime.leave(actor.player()); }
            server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
        }
    }

    /** Embedded clients do not advertise the UI channel; observe the same ack send() projects on the wire. */
    private static long ack(InstanceService runtime, UUID player) throws Exception {
        var sessions = runtime.ui().getClass().getDeclaredField("sessions"); sessions.setAccessible(true);
        Object session = ((Map<?, ?>) sessions.get(runtime.ui())).get(player);
        var acknowledged = session.getClass().getDeclaredField("acknowledged"); acknowledged.setAccessible(true);
        return acknowledged.getLong(session);
    }
}
