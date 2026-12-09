package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Actual PlayerList removal, save/load and replacement body; watchdog timestamps are seeded explicitly. */
@GameTestHolder("saodg_reconnect")
@PrefixGameTestTemplate(false)
public final class ReconnectGameTest {
    @GameTest(template = "empty", batch = "reconnect", timeoutTicks = 4000)
    public static void replacementBodyRejoinsTrustedRoomButExpiredWindowReturnsHome(GameTestHelper helper) {
        start(helper, false, false);
    }
    @GameTest(template = "empty", batch = "boss_reconnect", timeoutTicks = 4000)
    public static void bossOfflineWindowCancelsWindupAndPausesSealTimeout(GameTestHelper helper) {
        start(helper, true, false);
    }
    @GameTest(template = "empty", batch = "settlement_reconnect", timeoutTicks = 4000)
    public static void memberRejoinsOpenSettlement(GameTestHelper helper) {
        start(helper, true, true);
    }
    private static void start(GameTestHelper helper, boolean bossMode, boolean settlementMode) {
        helper.startSequence().thenWaitUntil(() -> {
            var runtime = InstanceService.require(helper.getLevel().getServer());
            helper.assertTrue(runtime.runs().stream().allMatch(run -> runtime.slots().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED),
                    "Waiting for previous instance jobs");
        }).thenExecute(() -> {
            try { new Fixture(helper, bossMode, settlementMode).start(); }
            catch (Exception error) { throw new GameTestAssertException("Reconnect setup: " + error); }
        });
    }
    private record Actor(ServerPlayer player, EmbeddedChannel channel) {}
    private static final class Fixture {
        final GameTestHelper helper;
        final InstanceService runtime;
        final boolean bossMode, settlementMode;
        final List<Actor> actors = new ArrayList<>();
        final boolean oldEnabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get();
        final boolean oldRewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        final boolean oldVanilla = SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get();
        final boolean oldSkills = SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get();
        final int oldTimeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        final int oldWindow = SaodgConfig.RECONNECT_WINDOW_TICKS.get();
        final boolean oldKeep;
        final int pendingBefore;
        final UUID memberId = UUID.randomUUID();
        Actor leader, member;
        ServerPlayer originalBody;
        InstanceService.RuntimeRun run;
        BlockPos home, arrival;
        ListTag inventory;
        int stage, room;
        long disconnectedAt, revision;
        long downedWatchdog, uncertainWatchdog;
        long offlineElapsed;
        int offlineRoster;
        ListTag leaderInventory;
        cn.saodg.application.EncounterService.BossRuntime bossState;
        net.minecraft.world.entity.LivingEntity boss;
        long sealOrigin;
        net.minecraft.world.level.ChunkPos homeChunk;
        boolean forcedHome;
        int keys;
        boolean closed;
        Fixture(GameTestHelper helper, boolean bossMode, boolean settlementMode) {
            this.helper = helper; this.bossMode = bossMode; this.settlementMode = settlementMode; runtime = InstanceService.require(helper.getLevel().getServer());
            oldKeep = helper.getLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY); pendingBefore = runtime.pendingReturns();
        }
        void start() throws Exception {
            var server = helper.getLevel().getServer();
            helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
            SaodgConfig.GENERATION_TIMEOUT_TICKS.set(1800); SaodgConfig.RECONNECT_WINDOW_TICKS.set(bossMode ? 80 : 20);
            if (bossMode) {
                SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(false);
                SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(true);
            }
            try {
                home = bossMode ? new BlockPos(1000, 70, 1000) : helper.absolutePos(new BlockPos(1, 1, 1));
                if (bossMode) {
                    homeChunk = new net.minecraft.world.level.ChunkPos(home);
                    forcedHome = !helper.getLevel().getForcedChunks().contains(homeChunk.toLong());
                    if (forcedHome) { helper.getLevel().setChunkForced(homeChunk.x, homeChunk.z, true); }
                    for (BlockPos pos : BlockPos.betweenClosed(home.offset(-3, -1, -3), home.offset(3, 2, 3))) {
                        helper.getLevel().setBlock(pos, pos.getY() < home.getY() ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
                    }
                }
                helper.getLevel().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2);
                helper.getLevel().setBlock(home, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
                leader = join(UUID.randomUUID(), "rejoin_leader"); member = join(memberId, "rejoin_member"); originalBody = member.player();
                for (var actor : List.of(leader, member)) {
                    actor.player().teleportTo(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5, 23, 7);
                    actor.player().setGameMode(GameType.CREATIVE);
                }
                var stack = new ItemStack(Items.DIAMOND, 3); stack.getOrCreateTag().putString("saodg_reconnect_fixture", "preserve-full-nbt");
                member.player().getInventory().setItem(0, stack); inventory = member.player().getInventory().save(new ListTag());
                runtime.createLobby(leader.player(), "trial"); var lobby = runtime.invite(leader.player(), member.player());
                lobby = runtime.joinLobby(member.player(), leader.player().getUUID());
                runtime.confirm(leader.player(), lobby.revision()); runtime.confirm(member.player(), lobby.revision());
                run = runtime.run(runtime.startLobby(leader.player(), lobby.revision(), 88413L));
                helper.onEachTick(() -> {
                    if (closed) { return; }
                    try { tick(); }
                    catch (Exception error) { close(); throw new GameTestAssertException("Reconnect stage " + stage + ": " + error); }
                });
            } catch (Exception error) { close(); throw error; }
        }
        void tick() throws Exception {
            if (bossMode) { tickBoss(); return; }
            var server = helper.getLevel().getServer();
            if (stage < 4) { check(runtime.run(run.record.id) == run && run.record.phase != RunPhase.RETURNING && run.record.phase != RunPhase.CLEANING,
                    "The online peer must keep this actual instance alive during member reconnects"); }
            switch (stage) {
                case 0 -> {
                    if (run.record.phase != RunPhase.EXPLORING) { return; }
                    room = run.bloodRoute.rooms().get(1);
                    var placed = run.layout.rooms().get(room); var definition = run.snapshot.rooms().get(placed.definitionId());
                    arrival = StructurePlacer.world(run.record.slot, placed, definition, definition.arrival());
                    runtime.teleportToRoom(run, member.player(), room); stage++;
                }
                case 1 -> {
                    // Discovery and lastRoom must come from ordinary production sampling, not an injected checkpoint.
                    if (!run.record.discovered.contains(room) || server.getTickCount() % 5 != 1) { return; }
                    check(runtime.encounters().legalPosition(run, member.player()), "The checkpoint room must be legally reached through the first open connection");
                    keys = run.record.keys; revision = run.record.revision;
                    // Standalone has no native downed owner; exercise its watchdog bookkeeping through real login events.
                    downedWatchdog = server.getTickCount() - 80L; uncertainWatchdog = server.getTickCount() - 190L;
                    run.downedSince.put(memberId, downedWatchdog); run.uncertainSince.put(memberId, uncertainWatchdog);
                    disconnect(member); disconnectedAt = server.getTickCount(); stage++;
                    check(run.disconnectedSince.containsKey(memberId), "Actual logout must pause this member's watchdog clocks");
                    check(server.getPlayerList().getPlayer(memberId) == null && runtime.ownerOf(originalBody) == null,
                            "The actual old body must leave PlayerList and lose ownership");
                }
                case 2 -> {
                    if (server.getTickCount() - disconnectedAt < 5) { return; }
                    check(server.getPlayerList().getPlayer(memberId) == null, "The member must stay genuinely offline across ticks");
                    member = join(memberId, "rejoin_member");
                    long paused = server.getTickCount() - disconnectedAt;
                    check(run.downedSince.get(memberId) == downedWatchdog + paused
                                    && run.uncertainSince.get(memberId) == uncertainWatchdog + paused
                                    && !run.disconnectedSince.containsKey(memberId),
                            "Rejoin must exclude offline ticks without erasing prior online watchdog time");
                    check(member.player() != originalBody && server.getPlayerList().getPlayer(memberId) == member.player(), "Rejoin must publish a different actual body with the same UUID");
                    check(member.player().level().dimension().equals(run.record.dimensionKey())
                                    && member.player().position().distanceToSqr(arrival.getX() + .5, arrival.getY(), arrival.getZ() + .5) < .01
                                    && runtime.ownerOf(member.player()).equals(run.record.id) && runtime.ownerOf(originalBody) == null,
                            "Real login event must send the new body to the trusted non-entry arrival and cannot reauthorize the old body");
                    check(run.record.keys == keys && run.record.revision == revision && !run.record.eliminated.contains(memberId)
                                    && runtime.pendingReturns() == pendingBefore + 2 && inventory.equals(member.player().getInventory().save(new ListTag())),
                            "Short rejoin preserves run progress, returns, eligibility and full-NBT inventory");
                    disconnect(member); disconnectedAt = server.getTickCount(); stage++;
                }
                case 3 -> {
                    if (server.getTickCount() - disconnectedAt < 25) { return; }
                    member = join(memberId, "rejoin_member");
                    check(member.player().level() == helper.getLevel() && member.player().position().distanceToSqr(home.getX() + .5, home.getY(), home.getZ() + .5) < .01
                                    && member.player().gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                            "Expired actual reconnect must return home and restore the original game mode");
                    check(run.record.eliminated.contains(memberId) && runtime.ownerOf(member.player()) == null && runtime.runForPlayer(memberId) == null
                                    && !run.disconnectedSince.containsKey(memberId)
                                    && runtime.pendingReturns() == pendingBefore + 1 && inventory.equals(member.player().getInventory().save(new ListTag())),
                            "Expiry releases only the member's return marker, keeps inventory, and never revives their participation");
                    disconnect(member); member = join(memberId, "rejoin_member");
                    check(member.player().level() == helper.getLevel() && runtime.runForPlayer(memberId) == null && run.record.eliminated.contains(memberId),
                            "A second new body cannot regain expired membership");
                    leaderInventory = leader.player().getInventory().save(new ListTag());
                    offlineRoster = run.record.managed.size(); offlineElapsed = run.record.elapsed;
                    disconnect(leader); disconnectedAt = server.getTickCount(); stage = 4;
                }
                case 4 -> {
                    check(run.record.phase == RunPhase.EXPLORING && run.record.managed.size() == offlineRoster,
                            "No eligible online members must preserve the reconnect window without spawning another roster");
                    if (server.getTickCount() - disconnectedAt < 5) { return; }
                    check(run.record.elapsed > offlineElapsed && server.getPlayerList().getPlayer(memberId) == member.player(),
                            "The run clock continues while the eliminated member stays online outside the dungeon");
                    UUID leaderId = leader.player().getUUID(); ServerPlayer oldLeader = leader.player();
                    leader = join(leaderId, "rejoin_leader");
                    check(run.record.id.equals(runtime.ownerOf(leader.player())) && runtime.ownerOf(oldLeader) == null
                                    && leader.player().level().dimension().equals(run.record.dimensionKey())
                                    && leaderInventory.equals(leader.player().getInventory().save(new ListTag())),
                            "Last eligible member can actually reconnect inside the window without authorizing the old body");
                    disconnect(leader); disconnectedAt = server.getTickCount(); stage = 6;
                }
                case 6 -> {
                    long offline = server.getTickCount() - disconnectedAt;
                    if (offline < 20) {
                        check(run.record.phase == RunPhase.EXPLORING && run.record.managed.size() == offlineRoster,
                                "The remaining member's fresh reconnect window stays open with enemy generation paused");
                        return;
                    }
                    if (run.record.phase.isCombatTimed()) {
                        check(offline <= 22, "The expired all-eligible-offline instance must terminate promptly"); return;
                    }
                    check(run.record.reason.equals("reconnect_window_expired"),
                            "An eliminated online member cannot turn the remaining party's disconnect expiry into defeat");
                    stage = 5;
                }
                case 5 -> {
                    if (runtime.run(run.record.id) != null) { return; }
                    check(runtime.pendingReturns() == pendingBefore + 1 && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.FREE,
                            "All-offline cleanup releases the slot while retaining the offline member's durable return");
                    leader = join(leader.player().getUUID(), "rejoin_leader");
                    check(leader.player().level() == helper.getLevel()
                                    && leader.player().position().distanceToSqr(home.getX() + .5, home.getY(), home.getZ() + .5) < .01
                                    && leader.player().gameMode.getGameModeForPlayer() == GameType.CREATIVE
                                    && runtime.runForPlayer(leader.player().getUUID()) == null
                                    && leaderInventory.equals(leader.player().getInventory().save(new ListTag())),
                            "Post-cleanup login must use the saved home and original mode/assets without reviving old membership");
                    check(runtime.pendingReturns() == pendingBefore && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.FREE,
                            "Normal abort/cleanup releases both return state and the real slot");
                    close(); helper.succeed();
                }
                default -> throw new IllegalStateException("Unexpected reconnect fixture stage");
            }
        }
        void tickBoss() throws Exception {
            long now = helper.getLevel().getServer().getTickCount();
            switch (stage) {
                case 0 -> {
                    if (run.record.phase != RunPhase.EXPLORING) { return; }
                    // Arrange the arena boundary directly; the separate combat fixture covers actual blood/portal progression.
                    run.record.phase = RunPhase.BOSS_READY; run.record.keys = 1;
                    var startBoss = runtime.encounters().getClass().getDeclaredMethod("startBoss", InstanceService.RuntimeRun.class);
                    startBoss.setAccessible(true); startBoss.invoke(runtime.encounters(), run);
                    bossState = runtime.encounters().rooms(run.record.id).values().stream().filter(value -> value.boss != null).findFirst().orElseThrow().boss;
                    boss = (net.minecraft.world.entity.LivingEntity) runtime.level(run).getEntity(bossState.entity);
                    check(boss != null && run.record.phase == RunPhase.BOSS_ACTIVE, "Production arena transfer and boss spawn must finish");
                    leaderInventory = leader.player().getInventory().save(new ListTag()); stage++;
                }
                case 1 -> {
                    if (!bossState.combat.diagnostic(now).equals("WINDUP")) { return; }
                    offlineElapsed = run.record.elapsed; disconnectBoth(now); stage++;
                }
                case 2 -> {
                    check(run.record.phase == RunPhase.BOSS_ACTIVE && !bossState.combat.diagnostic(now).equals("WINDUP")
                                    && !bossState.combat.diagnostic(now).equals("CHARGING"),
                            "No eligible fighters must discard the pending boss attack");
                    if (now - disconnectedAt < 5) { return; }
                    rejoinBoth();
                    check(bossState.combat.readyAt() >= now + bossState.definition.firstInterval() - 1
                                    && run.record.elapsed > offlineElapsed,
                            "Real reconnect must retain the full fresh attack interval while the global run clock continues");
                    boss.invulnerableTime = 0; boss.hurt(boss.level().damageSources().playerAttack(leader.player()), 100000); stage++;
                }
                case 3 -> {
                    if (bossState.stages.phase() != cn.saodg.domain.encounter.SentinelStages.Phase.SEALS) { return; }
                    // Age this bounded phase explicitly; fifteen offline ticks must not consume its final ten online ticks.
                    bossState.phaseStarted = now - bossState.definition.intermissionTicks() + 10;
                    sealOrigin = bossState.phaseStarted; offlineRoster = run.record.managed.size(); disconnectBoth(now); stage++;
                }
                case 4 -> {
                    check(run.record.phase == RunPhase.BOSS_ACTIVE && run.record.managed.size() == offlineRoster,
                            "Offline seal intermission must preserve the arena without adding guards");
                    if (now - disconnectedAt < 15) { return; }
                    check(bossState.phaseStarted - sealOrigin >= now - disconnectedAt - 1,
                            "Seal watchdog must exclude the actual offline ticks");
                    rejoinBoth(); disconnectedAt = now; stage++;
                }
                case 5 -> {
                    check(run.record.phase == RunPhase.BOSS_ACTIVE
                                    && bossState.stages.phase() == cn.saodg.domain.encounter.SentinelStages.Phase.SEALS,
                            "Rejoining the seal stage must not immediately expire its remaining online window");
                    if (now - disconnectedAt < 5) { return; }
                    check(cn.saodg.platform.forge.ReturnLocation.safe(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5),
                            "Fixture home must remain safe before cleanup: " + home + ", blocks="
                                    + helper.getLevel().getBlockState(home.below()) + "," + helper.getLevel().getBlockState(home)
                                    + "," + helper.getLevel().getBlockState(home.above()));
                    if (settlementMode) {
                        disconnect(member); disconnectedAt = now;
                        run.record.phase = RunPhase.SETTLING; runtime.settlement().begin(run, helper.getLevel().getServer());
                        stage = 7; return;
                    }
                    runtime.abort(run.record.id, "boss_reconnect_fixture_complete"); stage++;
                }
                case 6 -> {
                    if (runtime.run(run.record.id) != null) { return; }
                    check(runtime.pendingReturns() == pendingBefore && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.FREE
                                    && inventory.equals(member.player().getInventory().save(new ListTag()))
                                    && leaderInventory.equals(leader.player().getInventory().save(new ListTag())),
                            "Boss reconnect cleanup must release returns and slot while preserving both inventories");
                    close(); helper.succeed();
                }
                case 7 -> {
                    if (now - disconnectedAt < 5) { return; }
                    member = join(memberId, "rejoin_member");
                    check(runtime.runForPlayer(memberId) == run && !run.record.eliminated.contains(memberId)
                                    && member.player().level().dimension().equals(run.record.dimensionKey())
                                    && runtime.encounters().roomAt(run, member.player().blockPosition()).kind() == cn.saodg.domain.layout.Layout.Kind.BOSS,
                            "A member reconnecting within both windows returns to the settlement boss room");
                    var chest = (cn.saodg.platform.forge.entity.DungeonRewardChest) runtime.level(run).getEntity(run.rewardChestEntity);
                    check(chest != null, "Settlement reward entrance remains available");
                    member.player().setPos(chest.getX(), chest.getY(), chest.getZ() + 3);
                    check(runtime.settlement().interact(member.player(), chest), "Reconnected real member can open the reward entrance");
                    disconnect(member); run.rewardUntil = now;
                    member = join(memberId, "rejoin_member");
                    check(runtime.runForPlayer(memberId) == null && run.record.eliminated.contains(memberId)
                                    && member.player().level() == helper.getLevel(),
                            "An expired settlement rejects reconnect even within the disconnect window");
                    runtime.leave(leader.player()); stage = 6;
                }
                default -> throw new IllegalStateException("Unexpected boss reconnect stage " + stage);
            }
        }
        void disconnectBoth(long now) {
            disconnect(leader); disconnect(member); disconnectedAt = now;
        }
        void rejoinBoth() throws Exception {
            ServerPlayer oldLeader = leader.player(), oldMember = member.player();
            leader = join(oldLeader.getUUID(), "rejoin_leader"); member = join(memberId, "rejoin_member");
            for (Actor actor : List.of(leader, member)) {
                check(run.record.id.equals(runtime.ownerOf(actor.player()))
                                && actor.player().level().dimension().equals(run.record.dimensionKey())
                                && runtime.encounters().roomAt(run, actor.player().blockPosition()).kind() == cn.saodg.domain.layout.Layout.Kind.BOSS,
                        "Actual replacement bodies must rejoin the independent boss arena");
            }
            check(runtime.ownerOf(oldLeader) == null && runtime.ownerOf(oldMember) == null,
                    "Disconnected boss bodies cannot regain gameplay ownership");
        }
        Actor join(UUID id, String name) throws Exception {
            var connection = new Connection(PacketFlow.SERVERBOUND); var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
            connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
            NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("reconnect-test", 0, ConnectionProtocol.LOGIN));
            var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(id, name));
            Actor actor = new Actor(player, channel); actors.add(actor); helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player); return actor;
        }
        void disconnect(Actor actor) {
            helper.getLevel().getServer().getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
        }
        void check(boolean value, String message) { helper.assertTrue(value, message); }
        void close() {
            if (closed) { return; } closed = true;
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(oldEnabled); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(oldRewards);
            SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(oldVanilla);
            SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(oldSkills);
            SaodgConfig.GENERATION_TIMEOUT_TICKS.set(oldTimeout); SaodgConfig.RECONNECT_WINDOW_TICKS.set(oldWindow);
            helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, helper.getLevel().getServer());
            for (var actor : actors) {
                try {
                    if (helper.getLevel().getServer().getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { disconnect(actor); }
                } finally { actor.channel().finishAndReleaseAll(); }
            }
            if (forcedHome) { helper.getLevel().setChunkForced(homeChunk.x, homeChunk.z, false); }
        }
    }
}
