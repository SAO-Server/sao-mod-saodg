package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.DungeonWorldData;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.UiSyncService;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.NetworkHooks;

import java.util.UUID;

@GameTestHolder("saodg_start")
@PrefixGameTestTemplate(false)
public final class LobbyStartDiagnosticsGameTest {
    private record Actor(ServerPlayer player, EmbeddedChannel channel) {}
    @GameTest(template = "empty")
    public static void bothPartyViewsMatchActualEnvironmentRejection(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        boolean enabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get(); var preset = SaodgConfig.PRESET.get();
        boolean unrestricted = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        boolean floors = SaodgConfig.REQUIRE_SAO_FLOORS.get();
        var difficulty = server.getWorldData().getDifficulty();
        var dataField = InstanceService.class.getDeclaredField("data"); dataField.setAccessible(true);
        var data = (DungeonWorldData) dataField.get(runtime); var healthField = DungeonWorldData.class.getDeclaredField("healthy"); healthField.setAccessible(true);
        boolean healthy = healthField.getBoolean(data); Actor owner = null, guest = null;
        try {
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(false);
            owner = actor(server, "start_owner"); guest = actor(server, "start_guest");
            runtime.createLobby(owner.player(), "trial"); runtime.invite(owner.player(), guest.player()); runtime.joinLobby(guest.player(), owner.player().getUUID());
            var originalLobby = runtime.lobbyFor(owner.player().getUUID());
            server.setDifficulty(Difficulty.NORMAL, true); SaodgConfig.PRESET.set(SaodgConfig.Preset.STANDALONE); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(false);
            check(helper, runtime, owner.player(), guest.player(), "saodg.ui.development_disabled");
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.PRESET.set(SaodgConfig.Preset.SAO_SERVER);
            check(helper, runtime, owner.player(), guest.player(), "saodg.ui.formal_preset");
            SaodgConfig.PRESET.set(SaodgConfig.Preset.STANDALONE); server.setDifficulty(Difficulty.PEACEFUL, true);
            check(helper, runtime, owner.player(), guest.player(), "saodg.error.peaceful");
            server.setDifficulty(Difficulty.NORMAL, true); healthField.setBoolean(data, false);
            check(helper, runtime, owner.player(), guest.player(), "saodg.ui.storage_unavailable");
            healthField.setBoolean(data, healthy);
            helper.assertTrue(runtime.startEnvironmentBlocker().isEmpty() && snapshot(runtime, owner.player()).getString("entry_blocker").isEmpty(), "Restored healthy test environment must clear its environment hint");
            helper.assertTrue(runtime.lobbyFor(owner.player().getUUID()).equals(originalLobby) && runtime.runs().isEmpty(), "Rejected starts and diagnostic snapshots cannot change roster/readiness or allocate an instance");
            SaodgConfig.REQUIRE_SAO_FLOORS.set(true);
            helper.assertTrue(!runtime.progression().rejection(owner.player(), runtime.content().dungeons().get("saodg:ruins_01"), "elite").isEmpty(), "Missing authoritative SAO floor progress blocks qualification");
            SaodgConfig.REQUIRE_SAO_FLOORS.set(false);
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(false); SaodgConfig.PRESET.set(SaodgConfig.Preset.SAO_SERVER);
            helper.assertTrue(runtime.startEnvironmentBlocker().isEmpty() && snapshot(runtime, owner.player()).getBoolean("development_enabled")
                    && runtime.progression().rejection(owner.player(), runtime.content().dungeons().get("saodg:ruins_01"), "elite").isEmpty(), "Open entry must ignore legacy opt-in, preset and elite prerequisites in server and UI");
            healthField.setBoolean(data, false); check(helper, runtime, owner.player(), guest.player(), "saodg.ui.storage_unavailable"); healthField.setBoolean(data, healthy);
            helper.succeed();
        } finally {
            SaodgConfig.REQUIRE_SAO_FLOORS.set(floors); healthField.setBoolean(data, healthy); SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(unrestricted); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(enabled); SaodgConfig.PRESET.set(preset); server.setDifficulty(difficulty, true);
            try { if (owner != null && runtime.lobbyFor(owner.player().getUUID()) != null) { runtime.leave(owner.player()); } }
            finally { try { close(server, guest); } finally { close(server, owner); } }
        }
    }
    private static void check(GameTestHelper helper, InstanceService runtime, ServerPlayer owner, ServerPlayer guest, String reason) throws Exception {
        helper.assertTrue(snapshot(runtime, owner).getString("entry_blocker").equals(reason) && snapshot(runtime, guest).getString("entry_blocker").equals(reason), "Both actual party projections must report " + reason);
        boolean rejected = false;
        try { runtime.startLobby(owner, runtime.lobbyFor(owner.getUUID()).revision(), 73921); }
        catch (IllegalStateException error) { rejected = reason.equals(error.getMessage()); }
        helper.assertTrue(rejected, "Actual server start must reject with the projected environment reason: " + reason);
    }
    private static CompoundTag snapshot(InstanceService runtime, ServerPlayer player) throws Exception {
        var method = UiSyncService.class.getDeclaredMethod("snapshot", ServerPlayer.class, String.class); method.setAccessible(true);
        return (CompoundTag) method.invoke(runtime.ui(), player, "");
    }
    private static Actor actor(MinecraftServer server, String name) throws Exception {
        var connection = new Connection(PacketFlow.SERVERBOUND); var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
        NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("start-diagnostics", 0, ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(UUID.randomUUID(), name));
        try { server.getPlayerList().placeNewPlayer(connection, player); return new Actor(player, channel); }
        catch (Exception error) { channel.finishAndReleaseAll(); throw error; }
    }
    private static void close(MinecraftServer server, Actor actor) {
        if (actor == null) { return; }
        try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
        finally { actor.channel().finishAndReleaseAll(); }
    }
}
