package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.DungeonSounds;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_sound")
@PrefixGameTestTemplate(false)
public final class SoundGameTest {
    @GameTest(template = "empty")
    public static void soundsStayWithinRunRangeAndPersonalRecipient(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var service = InstanceService.require(server);
        var runs = SoundGameTest.<InstanceService.RuntimeRun>map(service, "runs");
        var memberships = SoundGameTest.<UUID>map(service, "playerRuns");
        var actors = new ArrayList<Actor>();
        UUID runId = UUID.randomUUID(), otherId = UUID.randomUUID();
        try {
            for (int i = 0; i < 3; i++) { actors.add(actor(helper, "sound_" + i)); }
            var member = actors.get(0); var peer = actors.get(1); var outsider = actors.get(2);
            var content = service.content(); var definition = content.dungeons().get("saodg:ruins_01");
            var layout = new LayoutGenerator().generate(912L, content.hash(), definition.sequences().get("trial"), content.pool(definition));
            var record = new RunRecord(runId, 0, List.of(member.player().getUUID(), peer.player().getUUID()), layout, content, definition, "trial");
            record.phase = RunPhase.EXPLORING;
            var run = new InstanceService.RuntimeRun(record, layout, content); runs.put(runId, run);
            var other = new RunRecord(otherId, 1, List.of(outsider.player().getUUID()), layout, content, definition, "trial");
            other.phase = RunPhase.EXPLORING; runs.put(otherId, new InstanceService.RuntimeRun(other, layout, content));
            memberships.put(member.player().getUUID(), runId); memberships.put(peer.player().getUUID(), runId);
            memberships.put(outsider.player().getUUID(), otherId);
            var at = helper.absolutePos(new BlockPos(1, 2, 1));
            for (var actor : actors) { actor.player().setPos(at.getX() + .5, at.getY() + .5, at.getZ() + .5); sounds(actor); }

            for (var cue : DungeonSounds.Cue.values()) { helper.assertTrue(cue.event() != null, "Every cue is registered"); }
            DungeonSounds.at(run, helper.getLevel(), at, DungeonSounds.Cue.DOOR_OPEN);
            helper.assertTrue(sounds(member) == 1 && sounds(peer) == 1 && sounds(outsider) == 0,
                    "Overlapping coordinates cannot leak sounds into another run");
            peer.player().setPos(at.getX() + 40, at.getY(), at.getZ());
            DungeonSounds.at(run, helper.getLevel(), at, DungeonSounds.Cue.PUZZLE_CLICK);
            helper.assertTrue(sounds(member) == 1 && sounds(peer) == 0, "Spatial cues respect the 16-block radius");
            DungeonSounds.party(server, run, DungeonSounds.Cue.KEY_PICKUP);
            helper.assertTrue(sounds(member) == 1 && sounds(peer) == 1 && sounds(outsider) == 0,
                    "Shared run progress reaches distant members, never outsiders");
            record.eliminated.add(peer.player().getUUID());
            DungeonSounds.party(server, run, DungeonSounds.Cue.BOSS_WARNING);
            helper.assertTrue(sounds(member) == 1 && sounds(peer) == 0, "Eliminated members receive no encounter cues");
            DungeonSounds.personal(peer.player(), DungeonSounds.Cue.TELEPORT);
            helper.assertTrue(sounds(peer) == 1 && sounds(member) == 0 && sounds(outsider) == 0,
                    "Return/teleport feedback reaches only its recipient, including an eliminated returnee");
            memberships.remove(member.player().getUUID());
            DungeonSounds.at(run, helper.getLevel(), at, DungeonSounds.Cue.DOOR_OPEN);
            helper.assertTrue(sounds(member) == 0, "Historical membership alone cannot receive spatial sounds");
            helper.succeed();
        } finally {
            runs.remove(runId); runs.remove(otherId);
            for (var actor : actors) {
                memberships.remove(actor.player().getUUID()); server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
            }
        }
    }

    private record Actor(ServerPlayer player, EmbeddedChannel channel) {}

    private static Actor actor(GameTestHelper helper, String name) throws Exception {
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("sound-test", 0, ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player);
        return new Actor(player, channel);
    }

    private static int sounds(Actor actor) {
        actor.channel().runPendingTasks();
        int count = 0; Object packet;
        while ((packet = actor.channel().readOutbound()) != null) { if (packet instanceof ClientboundSoundPacket) { count++; } }
        return count;
    }

    @SuppressWarnings("unchecked")
    private static <T> Map<UUID, T> map(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name); field.setAccessible(true);
        return (Map<UUID, T>) field.get(object);
    }
}
