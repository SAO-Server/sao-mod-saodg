package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.UiSyncService;
import cn.saodg.platform.forge.network.ClientAction;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.NetworkHooks;

import java.util.*;

@GameTestHolder("saodg_map")
@PrefixGameTestTemplate(false)
public final class MapProjectionGameTest {
    private record Actor(ServerPlayer player, EmbeddedChannel channel) {}
    @GameTest(template = "empty")
    public static void frontierFinePositionsAndReturnedCasualtyViewStayReadOnly(GameTestHelper helper) throws Exception {
        checkProjection(helper, "saodg:ruins_01", 33);
    }

    static void checkProjection(GameTestHelper helper, String dungeon, int stride) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        Actor viewer = actor(server, "map_viewer"), peer = null, outsider = null;
        var runs = MapProjectionGameTest.<InstanceService.RuntimeRun>map(runtime, "runs");
        var memberships = MapProjectionGameTest.<UUID>map(runtime, "playerRuns");
        UUID runId = UUID.randomUUID();
        try {
            peer = actor(server, "map_peer"); outsider = actor(server, "map_outside");
            var content = runtime.content(); var definition = content.dungeons().get(dungeon);
            var layout = new LayoutGenerator().generate(912L, content.hash(), definition.sequences().get("trial"), content.pool(definition));
            var record = new RunRecord(runId, 0, List.of(viewer.player().getUUID(), peer.player().getUUID()), layout, content, definition, "trial");
            record.phase = RunPhase.EXPLORING; record.discovered.add(0); record.completed.add(0);
            record.eliminated.add(viewer.player().getUUID()); record.confirmedPlayerDeaths.add(viewer.player().getUUID());
            var run = new InstanceService.RuntimeRun(record, layout, content); runs.put(runId, run);
            var origin = layout.rooms().get(0).origin();
            var teleport = InstanceService.class.getDeclaredMethod("controlledTeleport", ServerPlayer.class, ServerLevel.class,
                    double.class, double.class, double.class, float.class, float.class); teleport.setAccessible(true);
            teleport.invoke(runtime, peer.player(), server.getLevel(InstanceServiceDimension.KEY), origin.x() * stride + 12.25, 100d, origin.z() * stride + 14.75, 45f, 0f);
            memberships.put(peer.player().getUUID(), runId);
            helper.assertTrue(viewer.player().level() != peer.player().level() && runtime.runForPlayer(viewer.player().getUUID()) == null,
                    "A returned casualty is outside the instance and has no gameplay membership");
            var snapshot = snapshot(runtime.ui(), viewer.player()); var view = snapshot.getCompound("run");
            helper.assertTrue(view.getBoolean("read_only") && view.getInt("current_room") == -1 && !view.contains("room_objective"),
                    "Casualty may view progress without pretending to occupy a room or receiving mechanism controls");
            Set<Integer> expected = new HashSet<>(Set.of(0));
            layout.links().stream().filter(link -> !link.portal()).forEach(link -> {
                if (link.a() == 0) { expected.add(link.b()); } if (link.b() == 0) { expected.add(link.a()); }
            });
            Set<Integer> visible = new HashSet<>();
            for (var value : view.getList("rooms", Tag.TAG_COMPOUND)) {
                var room = (CompoundTag) value; visible.add(room.getInt("id"));
                helper.assertTrue(room.getInt("id") == 0 ? room.getBoolean("discovered")
                        : room.getString("kind").equals("UNKNOWN") && !room.getBoolean("completed") && !room.contains("definition")
                        && room.getList("cells", Tag.TAG_COMPOUND).size() == 1,
                        "Frontier exposes only one placeholder cell, not the unvisited footprint/template/type/completion");
                helper.assertTrue(room.getBoolean("main_route") == run.bloodRoute.rooms().contains(room.getInt("id")),
                        "Room route highlighting must come from the authoritative blood spine");
            }
            helper.assertTrue(visible.equals(expected) && visible.size() < layout.rooms().size() - 1 && record.discovered.equals(Set.of(0)),
                    "Outline expands only one actual connection and cannot discover rooms or reveal the entire map");
            for (var value : view.getList("links", Tag.TAG_COMPOUND)) {
                var link = (CompoundTag) value;
                helper.assertTrue(link.getBoolean("main_route") == (run.bloodRoute.rooms().contains(link.getInt("a")) && run.bloodRoute.rooms().contains(link.getInt("b"))),
                        "Only actual main-route connections receive route highlighting");
            }
            helper.assertTrue(view.getInt("cell_stride") == stride, "HUD stride");
            var team = view.getList("team", Tag.TAG_COMPOUND); var peerId = peer.player().getUUID();
            CompoundTag marker = team.stream().map(value -> (CompoundTag) value).filter(value -> value.getUUID("id").equals(peerId)).findFirst().orElseThrow();
            helper.assertTrue(marker.getFloat("map_x") == origin.x() * stride + 12.25f && marker.getFloat("map_z") == origin.z() * stride + 14.75f
                            && marker.getFloat("yaw") == 45 && !marker.getBoolean("self"),
                    "An outside casualty sees the actual teammate's fractional position and direction across dimensions");
            helper.assertTrue(!team.getCompound(0).contains("map_x") && !snapshot(runtime.ui(), outsider.player()).contains("run"),
                    "Returned casualty cannot gain a position marker; outsiders cannot view another run");
            runtime.ui().action(viewer.player(), new ClientAction(ClientAction.Kind.ROOM_ACTION, runId, record.revision, 1, "exit:0:0"));
            helper.assertTrue(snapshot(runtime.ui(), viewer.player()).getString("notice").equals("saodg.ui.stale_context") && record.revision == 0,
                    "Watching a run cannot authorize its gameplay packet context");
            record.confirmedPlayerDeaths.clear();
            helper.assertTrue(!snapshot(runtime.ui(), viewer.player()).contains("run"), "Voluntary removal without a confirmed death grants no spectator view");
            record.confirmedPlayerDeaths.add(viewer.player().getUUID());
            var lobby = runtime.createLobby(viewer.player(), "trial");
            helper.assertTrue(snapshot(runtime.ui(), viewer.player()).contains("lobby") && !snapshot(runtime.ui(), viewer.player()).contains("run"),
                    "A new lobby takes priority over a previous casualty view");
            runtime.leave(viewer.player());
            var mergedOpt = layout.rooms().stream().filter(room -> room.shape().cells().size() > 1).findFirst();
            if (mergedOpt.isPresent()) {
                var merged = mergedOpt.get();
                var mergedLink = layout.links().stream().filter(link -> !link.portal() && (link.a() == merged.index() || link.b() == merged.index())).findFirst().orElseThrow();
                int neighbor = mergedLink.a() == merged.index() ? mergedLink.b() : mergedLink.a();
                record.discovered.clear(); record.discovered.add(neighbor);
                var hiddenMerged = snapshot(runtime.ui(), viewer.player()).getCompound("run").getList("rooms", Tag.TAG_COMPOUND).stream()
                        .map(value -> (CompoundTag) value).filter(value -> value.getInt("id") == merged.index()).findFirst().orElseThrow();
                helper.assertTrue(hiddenMerged.getString("kind").equals("UNKNOWN") && hiddenMerged.getList("cells", Tag.TAG_COMPOUND).size() == 1,
                        "An actual merged room must stay a 1x1 unknown placeholder");
                var stub = hiddenMerged.getList("cells", Tag.TAG_COMPOUND).getCompound(0);
                helper.assertTrue(merged.occupied().contains(new cn.saodg.domain.layout.Cell(stub.getInt("x"), stub.getInt("z"))),
                        "Placeholder must sit inside the actual room at a reachable doorway");
                record.discovered.add(merged.index());
                var revealedMerged = snapshot(runtime.ui(), viewer.player()).getCompound("run").getList("rooms", Tag.TAG_COMPOUND).stream()
                        .map(value -> (CompoundTag) value).filter(value -> value.getInt("id") == merged.index()).findFirst().orElseThrow();
                helper.assertTrue(revealedMerged.getBoolean("discovered") && revealedMerged.getList("cells", Tag.TAG_COMPOUND).size() == merged.occupied().size(),
                        "Entering the room reveals its full merged shape instead of permanently rendering it as 1x1");
            }
            record.discovered.clear(); record.discovered.add(0);
            var boss = layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
            record.phase = RunPhase.BOSS_ACTIVE; record.discovered.add(boss.index());
            var bossView = snapshot(runtime.ui(), viewer.player()).getCompound("run");
            helper.assertTrue(bossView.getBoolean("boss_arena") && bossView.getList("rooms", Tag.TAG_COMPOUND).size() == 1,
                    "Casualty view follows the detached boss phase without a walking link");
            var arenaCells = bossView.getList("rooms", Tag.TAG_COMPOUND).getCompound(0).getList("cells", Tag.TAG_COMPOUND);
            var distinct = new java.util.HashSet<String>();
            arenaCells.forEach(value -> { var cell = (CompoundTag) value; distinct.add(cell.getInt("x") + ":" + cell.getInt("z")); });
            var expectedBossCells = boss.occupied().stream()
                    .map(cell -> (2 + cell.x() - boss.origin().x()) + ":" + (2 + cell.z() - boss.origin().z()))
                    .collect(java.util.stream.Collectors.toSet());
            helper.assertTrue(distinct.equals(expectedBossCells), "The arena projection keeps all occupied cells instead of collapsing them: " + distinct);
            record.phase = RunPhase.RETURNING;
            helper.assertTrue(!snapshot(runtime.ui(), viewer.player()).contains("run"), "Ending the run revokes the outside view");
            record.phase = RunPhase.EXPLORING; memberships.put(viewer.player().getUUID(), runId);
            record.eliminated.remove(viewer.player().getUUID());
            helper.assertTrue(runtime.viewingRunForPlayer(viewer.player().getUUID()) == runtime.runForPlayer(viewer.player().getUUID()),
                    "Actual active membership keeps priority over any previous view");
        } finally {
            memberships.remove(viewer.player().getUUID(), runId);
            if (peer != null) { memberships.remove(peer.player().getUUID(), runId); }
            runs.remove(runId);
            try { if (runtime.lobbyFor(viewer.player().getUUID()) != null) { runtime.leave(viewer.player()); } }
            finally { try { close(server, outsider); } finally { try { close(server, peer); } finally { close(server, viewer); } } }
        }
        helper.succeed();
    }
    private static CompoundTag snapshot(UiSyncService ui, ServerPlayer player) throws Exception {
        var method = UiSyncService.class.getDeclaredMethod("snapshot", ServerPlayer.class, String.class); method.setAccessible(true);
        // Use a neutral notice for projection checks; action rejection is read from the real session below.
        var sessions = MapProjectionGameTest.<Object>map(ui, "sessions"); var session = sessions.get(player.getUUID()); String notice = "";
        if (session != null) { var field = session.getClass().getDeclaredField("notice"); field.setAccessible(true); notice = (String) field.get(session); }
        return (CompoundTag) method.invoke(ui, player, notice);
    }
    @SuppressWarnings("unchecked") private static <T> Map<UUID, T> map(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<UUID, T>) field.get(object);
    }
    private static Actor actor(MinecraftServer server, String name) throws Exception {
        var connection = new Connection(PacketFlow.SERVERBOUND); var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
        NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("map-test", 0, ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(UUID.randomUUID(), name));
        try { server.getPlayerList().placeNewPlayer(connection, player); player.setGameMode(GameType.CREATIVE); player.setNoGravity(true); return new Actor(player, channel); }
        catch (Exception error) { channel.finishAndReleaseAll(); throw error; }
    }
    private static void close(MinecraftServer server, Actor actor) {
        if (actor == null) { return; }
        try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
        finally { actor.channel().finishAndReleaseAll(); }
    }
}
