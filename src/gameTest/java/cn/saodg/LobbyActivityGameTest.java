package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.network.ClientAction;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraftforge.gametest.*;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_lobby")
@PrefixGameTestTemplate(false)
public final class LobbyActivityGameTest {
    @GameTest(template = "empty", batch = "lobby_activity", timeoutTicks = 200)
    public static void realChangesRenewIdleDeadlineButReadsRepeatsAndLateRequestsDoNot(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var owner = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var guest = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(4, 2, 2)));
        int originalTimeout = SaodgConfig.LOBBY_TIMEOUT_TICKS.get(); boolean floors = SaodgConfig.REQUIRE_SAO_FLOORS.get();
        SaodgConfig.LOBBY_TIMEOUT_TICKS.set(2400); SaodgConfig.REQUIRE_SAO_FLOORS.set(false);
        try {
            var lobby = runtime.createLobby(owner.player(), "trial"); UUID id = lobby.id();
            deadline(runtime, id, 20); runtime.invite(owner.player(), guest.player()); renewed(helper, runtime, id);
            var invitation = runtime.invitationFor(guest.player().getUUID());
            deadline(runtime, id, 20); runtime.invite(owner.player(), guest.player());
            helper.assertTrue(runtime.lobbyRemaining(id) == 20 && invitation.equals(runtime.invitationFor(guest.player().getUUID())), "Resending an unchanged invitation cannot keep a party alive");
            lobby = runtime.joinLobby(guest.player(), owner.player().getUUID()); renewed(helper, runtime, id);
            deadline(runtime, id, 20); runtime.confirm(owner.player(), lobby.revision(), true); renewed(helper, runtime, id);
            deadline(runtime, id, 20); runtime.confirm(owner.player(), lobby.revision(), true);
            runtime.configure(owner.player(), "trial");
            runtime.ui().action(owner.player(), new ClientAction(ClientAction.Kind.SNAPSHOT, new UUID(0, 0), 0, 1, ""));
            helper.assertTrue(runtime.lobbyRemaining(id) == 20, "Identical ready/configuration and UI refresh do not extend idle time");
            var copy = new net.minecraft.server.level.ServerPlayer(server, helper.getLevel(), owner.player().getGameProfile());
            boolean rejected = false;
            try { runtime.confirm(copy, lobby.revision(), true); } catch (SecurityException expected) { rejected = true; }
            helper.assertTrue(rejected && runtime.lobbyRemaining(id) == 20, "A copied player cannot renew the party");
            runtime.confirm(guest.player(), lobby.revision(), true); renewed(helper, runtime, id);
            deadline(runtime, id, 20); runtime.unconfirm(guest.player(), lobby.revision()); renewed(helper, runtime, id);
            helper.assertTrue(runtime.deathRiskConfirmed(owner.player(), runtime.lobbyFor(owner.player().getUUID())), "Extending time does not invalidate the other member's risk acknowledgement");
            deadline(runtime, id, 20); runtime.unconfirm(guest.player(), lobby.revision());
            helper.assertTrue(runtime.lobbyRemaining(id) == 20, "Repeated withdrawal does not extend time");
            lobby = runtime.configure(owner.player(), "standard"); renewed(helper, runtime, id);
            deadline(runtime, id, 20); lobby = runtime.removeLobbyMember(owner.player(), guest.player().getUUID(), lobby.revision()); renewed(helper, runtime, id);
            runtime.invite(owner.player(), guest.player()); runtime.joinLobby(guest.player(), owner.player().getUUID());
            deadline(runtime, id, 20); runtime.leave(guest.player()); renewed(helper, runtime, id);

            deadline(runtime, id, 601); messages(owner.channel(), "saodg.lobby.expiring");
            var beforeWarning = runtime.lobbyFor(owner.player().getUUID()); runtime.tick();
            helper.assertTrue(messages(owner.channel(), "saodg.lobby.expiring") == 1 && runtime.lobbyRemaining(id) == 600
                    && beforeWarning.equals(runtime.lobbyFor(owner.player().getUUID())), "Thirty-second warning is visible without renewing or changing the party");
            runtime.tick(); helper.assertTrue(messages(owner.channel(), "saodg.lobby.expiring") == 0, "Warning is not spammed each tick");
            deadline(runtime, id, 1); runtime.tick();
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()) == null && messages(owner.channel(), "saodg.lobby.expired") == 1, "An actually idle party still expires once");

            lobby = runtime.createLobby(owner.player(), "trial"); deadline(runtime, lobby.id(), 0);
            rejected = false;
            try { runtime.confirm(owner.player(), lobby.revision(), true); } catch (IllegalStateException expected) { rejected = expected.getMessage().equals("saodg.lobby.expired"); }
            helper.assertTrue(rejected && runtime.lobbyFor(owner.player().getUUID()) == null, "A late mutation cannot revive an expired lobby before the cleanup tick");
            helper.succeed();
        } finally {
            if (runtime.lobbyFor(owner.player().getUUID()) != null) { runtime.leave(owner.player()); }
            SaodgConfig.LOBBY_TIMEOUT_TICKS.set(originalTimeout); SaodgConfig.REQUIRE_SAO_FLOORS.set(floors);
            server.getPlayerList().remove(owner.player()); owner.channel().finishAndReleaseAll();
            server.getPlayerList().remove(guest.player()); guest.channel().finishAndReleaseAll();
        }
    }
    private static void renewed(GameTestHelper helper, InstanceService runtime, UUID id) { helper.assertTrue(runtime.lobbyRemaining(id) == 2400, "A genuine successful preparation change must reset the idle deadline"); }
    @SuppressWarnings("unchecked") private static void deadline(InstanceService runtime, UUID id, long remaining) throws Exception {
        var expiry = InstanceService.class.getDeclaredField("lobbyExpiry"); expiry.setAccessible(true);
        var ticks = InstanceService.class.getDeclaredField("ticks"); ticks.setAccessible(true);
        ((Map<UUID, Long>) expiry.get(runtime)).put(id, ticks.getLong(runtime) + remaining);
    }
    private static int messages(io.netty.channel.embedded.EmbeddedChannel channel, String key) {
        int count = 0; Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundSystemChatPacket chat && chat.content().getContents() instanceof TranslatableContents text && text.getKey().equals(key)) { count++; }
            io.netty.util.ReferenceCountUtil.release(packet);
        }
        return count;
    }
}
