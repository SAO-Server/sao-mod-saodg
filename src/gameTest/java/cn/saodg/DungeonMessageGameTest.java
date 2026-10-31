package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.UiSyncService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("saodg_messages")
@PrefixGameTestTemplate(false)
public final class DungeonMessageGameTest {
    @GameTest(template = "empty", batch = "instance_messages", timeoutTicks = 8000)
    public static void messagesFollowAdmissionReturnReconnectAndReusedSlots(GameTestHelper helper) {
        helper.startSequence().thenWaitUntil(() -> {
            var runtime = InstanceService.require(helper.getLevel().getServer());
            helper.assertTrue(runtime.runs().stream().allMatch(run -> runtime.slots().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED),
                    "Waiting for other batches to release their instances");
        }).thenExecute(() -> {
            try { new Fixture(helper).start(); }
            catch (Exception error) { throw new GameTestAssertException("Message fixture setup: " + error); }
        });
    }

    private static final class Fixture {
        final GameTestHelper helper;
        final InstanceService runtime;
        final List<Actor> actors = new ArrayList<>();
        final boolean oldEnabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get();
        final boolean oldUnrestricted = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        final SaodgConfig.Preset oldPreset = SaodgConfig.PRESET.get();
        final boolean oldRewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        final boolean oldVanilla = SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get();
        final int oldTimeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        final boolean oldKeep;
        InstanceService.RuntimeRun first, second, replacement;
        int stage;
        boolean closed;

        Fixture(GameTestHelper helper) {
            this.helper = helper; runtime = InstanceService.require(helper.getLevel().getServer());
            oldKeep = helper.getLevel().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
        }
        void start() throws Exception {
            helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(true, helper.getLevel().getServer());
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(false);
            SaodgConfig.PRESET.set(SaodgConfig.Preset.SAO_SERVER); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
            SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(true); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(1800);
            try {
                for (int i = 0; i < 6; i++) { actors.add(Actor.join(helper, i)); }
                first = open(0, 88413);
                helper.onEachTick(() -> {
                    if (closed) { return; }
                    try { tick(); }
                    catch (Exception error) {
                        Saodg.LOGGER.error("Message fixture failed at stage {}", stage, error);
                        close(); throw new GameTestAssertException("Message fixture stage " + stage + ": " + error);
                    }
                });
            } catch (Exception error) { close(); throw error; }
        }
        InstanceService.RuntimeRun open(int offset, long seed) throws Exception {
            var leader = actors.get(offset).player(); var member = actors.get(offset + 1).player();
            runtime.createLobby(leader, "trial"); var lobby = runtime.invite(leader, member);
            lobby = runtime.joinLobby(member, leader.getUUID());
            runtime.confirm(leader, lobby.revision()); runtime.confirm(member, lobby.revision());
            int started = leader.server.getCommands().getDispatcher().execute("saodg start " + lobby.revision() + " " + seed, leader.createCommandSourceStack());
            check(started == 1 && runtime.runForPlayer(leader.getUUID()) != null, "A ready actual party must start normally: " + actors.get(offset).messages());
            return runtime.runForPlayer(leader.getUUID());
        }
        void tick() throws Exception {
            if (stage > 0 && stage < 4) { check(runtime.run(second.record.id) == second && second.record.phase == RunPhase.EXPLORING,
                    "The other party must remain active throughout return, cleanup and replacement"); }
            switch (stage) {
                case 0 -> {
                    if (first.record.phase != RunPhase.EXPLORING) { return; }
                    if (second == null) {
                        second = open(2, 88414); verifyMessages(first, second); return;
                    }
                    if (second.record.phase != RunPhase.EXPLORING) { return; }
                    check(first.record.slot != second.record.slot, "Concurrent parties must own different slots");
                    for (int i = 0; i < 4; i++) { check(actors.get(i).player().level().dimension().equals(InstanceServiceDimension.KEY), "All four members must be admitted to the shared dimension"); }
                    verifyMessages(first, second); verifyContexts();
                    runtime.leave(actors.get(0).player()); verifyNotice(first, Set.of(1));
                    verifyChat(0, Set.of(0, 4, 5));
                    runtime.leave(actors.get(1).player()); verifyNotice(first, Set.of()); stage++;
                }
                case 1 -> {
                    if (runtime.run(first.record.id) != null) { return; }
                    check(runtime.slots().get(first.record.slot).state() == SlotAllocator.State.FREE, "Replacement requires verified cleanup");
                    replacement = open(0, 88415);
                    check(replacement.record.slot == first.record.slot && !replacement.record.id.equals(first.record.id), "A reused slot must have a new run identity");
                    verifyNotice(first, Set.of()); verifyMessages(replacement, second); stage++;
                }
                case 2 -> {
                    if (replacement.record.phase != RunPhase.EXPLORING) { return; }
                    verifyNotice(first, Set.of()); verifyMessages(replacement, second); verifyContexts();
                    var previous = actors.get(0); UUID id = previous.player().getUUID();
                    previous.player().server.getPlayerList().remove(previous.player()); previous.channel().finishAndReleaseAll();
                    var rejoined = Actor.join(helper, 0, id); actors.set(0, rejoined);
                    check(rejoined.player() != previous.player() && runtime.runForPlayer(id) == replacement,
                            "A newly connected player object must recover only its current admitted run");
                    verifyMessages(replacement, second); verifyNotice(first, Set.of()); verifyContexts();
                    for (Actor actor : actors.subList(0, 4)) { runtime.leave(actor.player()); }
                    verifyNotice(replacement, Set.of()); verifyNotice(second, Set.of()); stage = 4;
                }
                case 4 -> {
                    if (runtime.run(replacement.record.id) != null || runtime.run(second.record.id) != null) { return; }
                    for (var run : List.of(first, second, replacement)) { check(runtime.slots().get(run.record.slot).state() == SlotAllocator.State.FREE, "Every fixture slot must be released"); }
                    close(); helper.succeed();
                }
                default -> throw new IllegalStateException("Unknown message stage");
            }
        }
        void verifyContexts() throws Exception {
            var method = UiSyncService.class.getDeclaredMethod("snapshot", ServerPlayer.class, String.class); method.setAccessible(true);
            for (Actor actor : actors) {
                var payload = (CompoundTag) method.invoke(runtime.ui(), actor.player(), "");
                var run = runtime.runForPlayer(actor.player().getUUID());
                check(run == null ? !payload.hasUUID("notification_context") : payload.hasUUID("notification_context") && payload.getUUID("notification_context").equals(run.record.id),
                        "Notification snapshots must follow current admission");
            }
        }
        void verifyMessages(InstanceService.RuntimeRun own, InstanceService.RuntimeRun other) throws Exception {
            verifyNotice(own, Set.of(0, 1)); verifyNotice(other, Set.of(2, 3));
            verifyChat(0, Set.of(0, 1)); verifyChat(2, Set.of(2, 3));
            verifyChat(4, Set.of(4, 5));
            var visitor = actors.get(5).player(); var homeLevel = visitor.serverLevel();
            // Admission correctly rejects ordinary travel; force only this fixture's level lookup,
            // synchronously, to exercise an unbound dungeon visitor without weakening that gate.
            visitor.setServerLevel(helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY));
            try { verifyChat(5, Set.of(5)); verifyChat(4, Set.of(4)); }
            finally { visitor.setServerLevel(homeLevel); }
            // Console broadcasts stay explicit server announcements.
            String marker = "saodg_test_" + UUID.randomUUID(); drain();
            var server = helper.getLevel().getServer();
            server.getPlayerList().broadcastChatMessage(net.minecraft.network.chat.PlayerChatMessage.system(marker), server.createCommandSourceStack(),
                    net.minecraft.network.chat.ChatType.bind(net.minecraft.network.chat.ChatType.SAY_COMMAND, server.createCommandSourceStack()));
            assertRecipients(marker, Set.of(0, 1, 2, 3, 4, 5));
        }
        void verifyNotice(InstanceService.RuntimeRun run, Set<Integer> expected) {
            String marker = "saodg_test_" + UUID.randomUUID(); drain();
            runtime.notifyRun(run, marker); assertRecipients(marker, expected);
        }
        void verifyChat(int sender, Set<Integer> expected) {
            String marker = "saodg_test_" + UUID.randomUUID(); drain();
            var player = actors.get(sender).player();
            player.server.getPlayerList().broadcastChatMessage(net.minecraft.network.chat.PlayerChatMessage.unsigned(player.getUUID(), marker), player,
                    net.minecraft.network.chat.ChatType.bind(net.minecraft.network.chat.ChatType.CHAT, player));
            assertRecipients(marker, expected);
        }
        void drain() { for (Actor actor : actors) { actor.messages(); } }
        void assertRecipients(String marker, Set<Integer> expected) {
            for (int i = 0; i < actors.size(); i++) {
                long count = actors.get(i).messages().stream().filter(text -> text.contains(marker)).count();
                check(count == (expected.contains(i) ? 1 : 0), "Message audience mismatch for actor " + i + ": " + marker + " received=" + count + " expected=" + expected);
            }
        }
        void check(boolean value, String message) { helper.assertTrue(value, message); }
        void close() {
            if (closed) { return; } closed = true;
            try {
                for (var run : new InstanceService.RuntimeRun[] {first, second, replacement}) {
                    if (run != null && runtime.run(run.record.id) == run) { runtime.abort(run.record.id, "message_fixture_cleanup"); }
                }
                for (Actor actor : actors) { runtime.returnPlayer(actor.player()); }
            } catch (Exception error) { Saodg.LOGGER.error("Message fixture return remains pending", error); }
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(oldEnabled); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(oldRewards);
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(oldUnrestricted); SaodgConfig.PRESET.set(oldPreset);
            SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(oldVanilla); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(oldTimeout);
            helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(oldKeep, helper.getLevel().getServer());
            for (Actor actor : actors) { actor.player().server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll(); }
        }
    }

    private record Actor(ServerPlayer player, io.netty.channel.embedded.EmbeddedChannel channel) {
        static Actor join(GameTestHelper helper, int index) throws Exception { return join(helper, index, UUID.randomUUID()); }
        static Actor join(GameTestHelper helper, int index, UUID id) throws Exception {
            var server = helper.getLevel().getServer();
            var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
            var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
            connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
            net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                    new net.minecraft.network.protocol.handshake.ClientIntentionPacket("message-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
            var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(id, "dg_chat_" + index));
            server.getPlayerList().placeNewPlayer(connection, player);
            if (InstanceService.require(server).runForPlayer(id) != null) { return new Actor(player, channel); }
            var home = helper.absolutePos(new BlockPos(1, 1, 1)); helper.getLevel().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2);
            helper.getLevel().setBlock(home, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
            player.teleportTo(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5, 37, 11); player.setGameMode(GameType.CREATIVE);
            player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(2000); player.setHealth(2000);
            return new Actor(player, channel);
        }
        List<String> messages() {
            List<String> result = new ArrayList<>(); Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerChatPacket chat) { result.add(chat.body().content()); }
                else if (packet instanceof net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket chat) { result.add(chat.message().getString()); }
                else if (packet instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket chat) { result.add(chat.content().getString()); }
                io.netty.util.ReferenceCountUtil.release(packet);
            }
            return result;
        }
    }
}
