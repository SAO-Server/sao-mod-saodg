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
            lobby = runtime.joinLobby(guest.player(), owner.player().getUUID());
            runtime.confirm(owner.player(), lobby.revision(), true); runtime.confirm(guest.player(), lobby.revision(), true);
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
            try { runtime.confirm(owner.player(), ready.revision(), true); } catch (IllegalStateException expected) { stale = true; }
            helper.assertTrue(stale && runtime.lobbyFor(owner.player().getUUID()).ready().isEmpty(), "Old confirmations cannot be reused after a roster edit");
            runtime.confirm(owner.player(), changed.revision(), true);
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).ready().equals(java.util.Set.of(owner.player().getUUID())), "The new one-member roster can confirm afresh");
            helper.succeed();
        } finally {
            try { if (runtime.lobbyFor(owner.player().getUUID()) != null) { runtime.leave(owner.player()); } }
            finally { try { close(server, guest); } finally { close(server, owner); } }
        }
    }
    @GameTest(template = "empty")
    public static void invitationsRequireConsentAndRejectForeignExpiredAndReplayedTokens(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var actors = new java.util.ArrayList<Actor>();
        try {
            for (int i = 0; i < 5; i++) { actors.add(actor(server, "invite_" + i)); }
            var owner = actors.get(0).player(); var guest = actors.get(1).player(); var stranger = actors.get(2).player();
            helper.assertTrue(!owner.hasPermissions(2) && !guest.hasPermissions(2), "Party creation and joining must work for non-operators");
            int created = server.getCommands().getDispatcher().execute("saodg party create", owner.createCommandSourceStack());
            helper.assertTrue(created == 1, "The public creation command must create the leader's party");
            var original = runtime.lobbyFor(owner.getUUID()); runtime.confirm(owner, original.revision(), true);
            var ready = runtime.lobbyFor(owner.getUUID()); runtime.invite(owner, guest);
            var invitation = runtime.invitationFor(guest.getUUID());
            helper.assertTrue(runtime.lobbyFor(guest.getUUID()) == null && runtime.lobbyFor(owner.getUUID()).equals(ready),
                    "Sending an invitation must not enroll another player or invalidate existing readiness");
            rejected(helper, () -> runtime.acceptInvitation(stranger, invitation.id()), "saodg.party.invitation_invalid");
            rejected(helper, () -> runtime.acceptInvitation(guest, UUID.randomUUID()), "saodg.party.invitation_invalid");
            runtime.declineInvitation(guest, invitation.id());
            rejected(helper, () -> runtime.acceptInvitation(guest, invitation.id()), "saodg.party.invitation_invalid");
            runtime.invite(owner, guest); var replacement = runtime.invitationFor(guest.getUUID());
            helper.assertTrue(!replacement.id().equals(invitation.id()), "Reinviting after decline must not revive the old chat button");
            rejected(helper, () -> runtime.acceptInvitation(guest, invitation.id()), "saodg.party.invitation_invalid");
            int joined = server.getCommands().getDispatcher().execute("saodg party join " + owner.getGameProfile().getName(), guest.createCommandSourceStack());
            helper.assertTrue(joined == 1 && runtime.lobbyFor(guest.getUUID()).members().size() == 2
                            && runtime.lobbyFor(owner.getUUID()).ready().isEmpty(), "Joining must be consensual and clear all previous confirmations");
            rejected(helper, () -> runtime.acceptInvitation(guest, replacement.id()), "saodg.party.invitation_invalid");
            for (int i = 2; i < 5; i++) { runtime.invite(owner, actors.get(i).player()); }
            runtime.joinLobby(actors.get(2).player(), owner.getUUID()); runtime.joinLobby(actors.get(3).player(), owner.getUUID());
            rejected(helper, () -> runtime.joinLobby(actors.get(4).player(), owner.getUUID()), "saodg.error.busy");
            helper.assertTrue(runtime.lobbyFor(owner.getUUID()).members().size() == 4 && runtime.lobbyFor(actors.get(4).player().getUUID()) == null,
                    "A previously invited fifth player cannot overfill the party when accepting");
            runtime.leave(owner);
            rejected(helper, () -> runtime.joinLobby(actors.get(4).player(), owner.getUUID()), "saodg.party.invitation_invalid");
            runtime.createLobby(owner, "trial"); runtime.invite(owner, guest);
            // Move only this invitation's deadline into the past; no global server clock/config changes.
            var field = InstanceService.class.getDeclaredField("invitations"); field.setAccessible(true);
            @SuppressWarnings("unchecked") var pending = (java.util.Map<UUID, InstanceService.Invitation>) field.get(runtime);
            var expiring = pending.get(guest.getUUID());
            pending.put(guest.getUUID(), new InstanceService.Invitation(expiring.id(), expiring.lobby(), expiring.owner(), 0));
            rejected(helper, () -> runtime.acceptInvitation(guest, expiring.id()), "saodg.party.invitation_invalid");
            helper.succeed();
        } finally {
            for (var actor : actors) { if (runtime.lobbyFor(actor.player().getUUID()) != null) { runtime.leave(actor.player()); } }
            for (var actor : actors) { close(server, actor); }
        }
    }
    @GameTest(template = "empty")
    public static void ordinaryPlayersCanCreateAndAcceptThroughUiIntents(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var owner = actor(server, "ui_leader"); var guest = actor(server, "ui_guest");
        try {
            runtime.ui().action(owner.player(), new ClientAction(ClientAction.Kind.CREATE, new UUID(0, 0), 0, 1, "trial"));
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()) != null && !owner.player().hasPermissions(2), "UI creation must be available to ordinary players");
            runtime.invite(owner.player(), guest.player()); var invitation = runtime.invitationFor(guest.player().getUUID());
            runtime.ui().action(guest.player(), new ClientAction(ClientAction.Kind.ACCEPT_INVITE, invitation.id(), 0, 1, ""));
            helper.assertTrue(runtime.lobbyFor(guest.player().getUUID()).id().equals(runtime.lobbyFor(owner.player().getUUID()).id()),
                    "The invited player's UI acceptance must join the correct party without needing an existing lobby context");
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
        for (var kind : List.of(ClientAction.Kind.ACCEPT_INVITE, ClientAction.Kind.DECLINE_INVITE)) {
            var invitation = new ClientAction(kind, UUID.randomUUID(), 0, 22, "");
            var bytes = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try { invitation.encode(bytes); helper.assertTrue(ClientAction.decode(bytes).equals(invitation), "Invitation token must survive the action packet"); }
            finally { bytes.release(); }
        }
        int current = Integer.parseInt(SaodgNetwork.PROTOCOL_VERSION);
        helper.assertTrue(SaodgNetwork.accepts(Integer.toString(current)) && !SaodgNetwork.accepts(Integer.toString(current - 1)),
                "Both endpoints must use the current party/action protocol " + current);
        helper.succeed();
    }
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void staleLeaveIntentsCannotCloseChangedOrReplacementLobbies(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var owner = actor(server, "leave_leader"); Actor guest;
        try { guest = actor(server, "leave_guest"); }
        catch (Exception error) { close(server, owner); throw error; }
        var original = runtime.createLobby(owner.player(), "trial");
        runtime.invite(owner.player(), guest.player()); runtime.joinLobby(guest.player(), owner.player().getUUID());
        var joined = runtime.lobbyFor(owner.player().getUUID());
        runtime.configure(owner.player(), "standard"); var changed = runtime.lobbyFor(owner.player().getUUID());
        runtime.confirm(owner.player(), changed.revision(), true); runtime.confirm(guest.player(), changed.revision(), true);
        var ready = runtime.lobbyFor(owner.player().getUUID());
        var ownerInventory = owner.player().getInventory().save(new net.minecraft.nbt.ListTag());
        var guestInventory = guest.player().getInventory().save(new net.minecraft.nbt.ListTag());
        int[] phase = {0}; long[] nextTick = {server.getTickCount()}; boolean[] finished = {false};
        Runnable cleanup = () -> {
            try { if (runtime.lobbyFor(owner.player().getUUID()) != null) { runtime.leave(owner.player()); } }
            catch (Exception error) { throw new IllegalStateException(error); }
            finally { try { close(server, guest); } finally { close(server, owner); } }
        };
        helper.onEachTick(() -> {
            if (finished[0] || server.getTickCount() < nextTick[0]) { return; }
            try {
                switch (phase[0]++) {
                    case 0 -> {
                        leaveIntent(runtime, owner.player(), original.id(), original.revision(), 1);
                        leaveIntent(runtime, guest.player(), joined.id(), joined.revision(), 1);
                        helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).equals(ready), "Roster and difficulty changes must invalidate both old leave intents, preserving all readiness");
                        staleLeaveNotice(helper, runtime, owner.player()); staleLeaveNotice(helper, runtime, guest.player());
                    }
                    case 1 -> {
                        leaveIntent(runtime, guest.player(), ready.id(), ready.revision(), 2);
                        var remaining = runtime.lobbyFor(owner.player().getUUID());
                        helper.assertTrue(runtime.lobbyFor(guest.player().getUUID()) == null && remaining.members().equals(List.of(owner.player().getUUID()))
                                        && remaining.ready().isEmpty() && remaining.revision() > ready.revision(), "A current member leave must still remove only that member and reset readiness");
                    }
                    case 2 -> {
                        var before = runtime.lobbyFor(owner.player().getUUID());
                        leaveIntent(runtime, owner.player(), ready.id(), ready.revision(), 2);
                        helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).equals(before), "A delayed owner confirmation must not dissolve the roster changed by a member leaving");
                        staleLeaveNotice(helper, runtime, owner.player());
                    }
                    case 3 -> {
                        var current = runtime.lobbyFor(owner.player().getUUID()); leaveIntent(runtime, owner.player(), current.id(), current.revision(), 3);
                        helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()) == null, "A fresh owner leave must still dissolve the current lobby");
                        runtime.createLobby(owner.player(), "trial");
                    }
                    case 4 -> {
                        var before = runtime.lobbyFor(owner.player().getUUID());
                        leaveIntent(runtime, owner.player(), original.id(), before.revision(), 4);
                        helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).equals(before), "Matching revision zero cannot authorize leaving a replacement lobby with a different ID");
                        staleLeaveNotice(helper, runtime, owner.player());
                    }
                    case 5 -> {
                        var current = runtime.lobbyFor(owner.player().getUUID()); leaveIntent(runtime, owner.player(), current.id(), current.revision(), 5);
                        helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()) == null && ownerInventory.equals(owner.player().getInventory().save(new net.minecraft.nbt.ListTag()))
                                && guestInventory.equals(guest.player().getInventory().save(new net.minecraft.nbt.ListTag())), "Current confirmation remains usable and all inventory stays unchanged");
                        finished[0] = true; cleanup.run(); helper.succeed();
                    }
                }
                nextTick[0] = server.getTickCount() + 4;
            } catch (Throwable error) {
                finished[0] = true;
                try { cleanup.run(); } finally { helper.fail("Leave intent probe: " + error); }
            }
        });
    }
    private static void leaveIntent(InstanceService runtime, ServerPlayer player, UUID context, long revision, long sequence) {
        var bytes = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try { new ClientAction(ClientAction.Kind.LEAVE, context, revision, sequence, "").encode(bytes); runtime.ui().action(player, ClientAction.decode(bytes)); }
        finally { bytes.release(); }
    }
    private static void staleLeaveNotice(GameTestHelper helper, InstanceService runtime, ServerPlayer player) throws Exception {
        var field = cn.saodg.platform.forge.UiSyncService.class.getDeclaredField("sessions"); field.setAccessible(true);
        var session = ((java.util.Map<?, ?>) field.get(runtime.ui())).get(player.getUUID());
        var notice = session.getClass().getDeclaredField("notice"); notice.setAccessible(true);
        helper.assertTrue("saodg.ui.stale_context".equals(notice.get(session)), "Stale leave must reach context validation, not silently disappear behind rate limiting");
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
