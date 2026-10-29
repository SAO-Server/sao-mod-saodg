package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.platform.forge.network.ClientAction;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.NetworkHooks;

import java.util.List;
import java.util.UUID;

@GameTestHolder("saodg_lobby")
@PrefixGameTestTemplate(false)
public final class LobbyMembershipGameTest {
    private record Actor(ServerPlayer player, EmbeddedChannel channel) {}
    @GameTest(template = "empty")
    public static void ownerCanRemoveOfflineLobbyMembersWithoutRetainingReadiness(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        Actor owner = actor(server, "lobby_owner"), guest = null;
        try {
            guest = actor(server, "lobby_guest");
            var lobby = runtime.createLobby(owner.player(), "trial"); lobby = runtime.invite(owner.player(), guest.player());
            runtime.confirm(owner.player(), lobby.revision()); runtime.confirm(guest.player(), lobby.revision());
            var ready = runtime.lobbyFor(owner.player().getUUID()); UUID guestId = guest.player().getUUID();
            helper.assertTrue(ready.ready().size() == 2, "Both actual members must confirm the original selection");
            var member = guest.player();
            rejected(helper, () -> runtime.removeLobbyMember(member, owner.player().getUUID(), ready.revision()), "saodg.error.owner");
            var copy = new ServerPlayer(server, helper.getLevel(), new GameProfile(owner.player().getUUID(), "copied_owner"));
            rejected(helper, () -> runtime.removeLobbyMember(copy, guestId, ready.revision()), "saodg.error.owner");
            rejected(helper, () -> runtime.removeLobbyMember(owner.player(), guestId, ready.revision() - 1), "saodg.ui.stale_context");
            rejected(helper, () -> runtime.removeLobbyMember(owner.player(), owner.player().getUUID(), ready.revision()), "saodg.lobby.remove_owner");
            rejected(helper, () -> runtime.removeLobbyMember(owner.player(), UUID.randomUUID(), ready.revision()), "saodg.lobby.member_missing");
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).equals(ready), "Rejected edits cannot alter roster, readiness or revision");
            var inventory = member.getInventory().save(new net.minecraft.nbt.ListTag());
            server.getPlayerList().remove(member);
            helper.assertTrue(server.getPlayerList().getPlayer(guestId) == null, "Guest must actually be offline before removal");
            var changed = runtime.removeLobbyMember(owner.player(), guestId, ready.revision());
            helper.assertTrue(changed.members().equals(List.of(owner.player().getUUID())) && changed.owner().equals(ready.owner())
                            && changed.revision() == ready.revision() + 1 && changed.ready().isEmpty() && changed.selection().equals(ready.selection()),
                    "Removing an offline member retains ownership/selection and invalidates all old confirmations");
            helper.assertTrue(runtime.lobbyFor(guestId) == null && inventory.equals(member.getInventory().save(new net.minecraft.nbt.ListTag())),
                    "Removal releases only this lobby membership without changing the removed player's inventory");
            boolean stale = false;
            try { runtime.confirm(owner.player(), ready.revision()); } catch (IllegalStateException expected) { stale = true; }
            helper.assertTrue(stale && runtime.lobbyFor(owner.player().getUUID()).ready().isEmpty(), "Old confirmations cannot be reused after a roster edit");
            runtime.confirm(owner.player(), changed.revision());
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).ready().equals(java.util.Set.of(owner.player().getUUID())), "The new one-member roster can confirm afresh");
            helper.succeed();
        } finally {
            try { if (runtime.lobbyFor(owner.player().getUUID()) != null) { runtime.leave(owner.player()); } }
            finally { try { close(server, guest); } finally { close(server, owner); } }
        }
    }
    @GameTest(template = "empty")
    public static void removalIntentRoundTripsAndPreviousProtocolIsRejected(GameTestHelper helper) {
        var intent = new ClientAction(ClientAction.Kind.REMOVE_MEMBER, UUID.randomUUID(), 9, 21, UUID.randomUUID().toString());
        var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try { intent.encode(buffer); helper.assertTrue(ClientAction.decode(buffer).equals(intent), "Removal keeps exact lobby, revision and member identity over the wire"); }
        finally { buffer.release(); }
        helper.assertTrue(SaodgNetwork.accepts("18") && !SaodgNetwork.accepts("17"), "Both endpoints must use the current map/action protocol 18");
        helper.succeed();
    }
    private static Actor actor(MinecraftServer server, String name) throws Exception {
        var connection = new Connection(PacketFlow.SERVERBOUND); var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
        NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("lobby-test", 0, ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(UUID.randomUUID(), name));
        try { server.getPlayerList().placeNewPlayer(connection, player); return new Actor(player, channel); }
        catch (Exception error) { channel.finishAndReleaseAll(); throw error; }
    }
    private static void close(MinecraftServer server, Actor actor) {
        if (actor == null) { return; }
        try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
        finally { actor.channel().finishAndReleaseAll(); }
    }
    @FunctionalInterface private interface Checked { void run(); }
    private static void rejected(GameTestHelper helper, Checked action, String reason) {
        boolean rejected = false;
        try { action.run(); } catch (RuntimeException expected) { rejected = reason.equals(expected.getMessage()); }
        helper.assertTrue(rejected, "Expected exact rejection: " + reason);
    }
}
