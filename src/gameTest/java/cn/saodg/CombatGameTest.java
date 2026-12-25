package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.encounter.EncounterProgress;
import cn.saodg.domain.encounter.SentinelStages;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder("saodg_combat")
@PrefixGameTestTemplate(false)
public final class CombatGameTest {
    public static final class CancelOneDeath {
        UUID entity;
        boolean canceled;
        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void cancel(LivingDeathEvent event) {
            if (event.getEntity().getUUID().equals(entity) && !canceled) {
                event.setCanceled(true); event.getEntity().setHealth(5); canceled = true;
            }
        }
    }

    @GameTest(template = "empty", batch = "combat", timeoutTicks = 32000)
    public static void allPuzzleRunsAndBossThresholdsThroughActualService(GameTestHelper helper) throws Exception {
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(InstanceService.require(helper.getLevel().getServer()).runs().stream()
                        .allMatch(r -> InstanceService.require(helper.getLevel().getServer()).slots().get(r.record.slot).state() == cn.saodg.domain.instance.SlotAllocator.State.QUARANTINED),
                "Waiting for retained recovery/cleanup jobs"))
                .thenExecute(() -> {
                    try { combatCycle(helper, 7, false); }
                    catch (Exception error) { throw new GameTestAssertException("Combat fixture setup failed: " + error); }
                });
    }

    static void endurance(GameTestHelper helper) throws Exception {
        combatCycle(helper, 50, true);
    }

    private static void combatCycle(GameTestHelper helper, int successfulRuns, boolean endurance) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("combat-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "saodg_combat"));
        server.getPlayerList().placeNewPlayer(connection, player);
        player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(2000); player.setHealth(2000);
        boolean settlementRecovery = ProcessRecoveryGameTest.preparingSettlement();
        BlockPos origin = settlementRecovery ? new BlockPos(1000, 70, 1000) : helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlock(origin.below(), Blocks.STONE.defaultBlockState(), 2);
        helper.getLevel().setBlock(origin, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(origin.above(), Blocks.AIR.defaultBlockState(), 2);
        player.teleportTo(helper.getLevel(), origin.getX() + .5, origin.getY(), origin.getZ() + .5, 0, 0); player.setGameMode(GameType.CREATIVE);
        boolean previousEnabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get();
        int previousGenerationTimeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        // This fixture checks gameplay, not wall-clock/entity-IO latency under accelerated GameTest ticks.
        SaodgConfig.GENERATION_TIMEOUT_TICKS.set(Math.max(1800, previousGenerationTimeout));
        boolean previousRewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        boolean previousMaterials = SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get();
        if (endurance) { SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.set(true); }
        var keep = helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY); boolean previousKeep = keep.get();
        var mobLoot = helper.getLevel().getGameRules().getRule(GameRules.RULE_DOMOBLOOT); boolean previousLoot = mobLoot.get(); mobLoot.set(true, server);
        keep.set(true, server); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true);
        // This fixture explicitly observes the prototype charge scheduler. Normal
        // development defaults may use vanilla boss AI instead and remain unchanged.
        boolean previousSkills = SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get();
        SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(true);
        boolean previousVanilla = SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get();
        SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(true);
        var persisted = player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        persisted.putLong("sao_kol_balance", settlementRecovery ? 456789L : 123456L); player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
        if (settlementRecovery) { player.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 3)); }
        Map<String, Long> puzzleSeeds = new TreeMap<>();
        var snapshot = Saodg.CONTENT.snapshot(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var puzzleTypes = snapshot.pool(definition).stream().filter(template -> template.kind() == Layout.Kind.PUZZLE)
                .map(template -> snapshot.rooms().get(template.id()).puzzle()).collect(java.util.stream.Collectors.toSet());
        for (long seed = 0; puzzleSeeds.size() < puzzleTypes.size() && seed < 1000; seed++) {
            var layout = new LayoutGenerator().generate(seed, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
            var puzzle = layout.rooms().stream().filter(r -> r.kind() == Layout.Kind.PUZZLE).findFirst().orElseThrow();
            puzzleSeeds.putIfAbsent(snapshot.rooms().get(puzzle.definitionId()).puzzle(), seed);
        }
        helper.assertTrue(puzzleSeeds.keySet().equals(puzzleTypes), "Every active puzzle type needs a reproducible test seed: " + puzzleSeeds.keySet());
        var seeds = new ArrayList<>(puzzleSeeds.values());
        for (long seed = 0; seeds.size() < successfulRuns; seed++) {
            if (!seeds.contains(seed)) { seeds.add(seed); }
        }
        seeds.add(seeds.get(0)); seeds.add(seeds.get(0));
        int[] iteration = {0}; UUID[] active = {null}; boolean[] canceledChecked = {false}; boolean[] disappearance = {false};
        InstanceService.RuntimeRun[] lastRun = {null};
        long[] settlementObserved = {-1};
        net.minecraft.nbt.ListTag[] expectedInventory = {new net.minecraft.nbt.ListTag()};
        long[] cancelTick = {-1}; UUID[] canceledEntity = {null};
        Set<String> readSecretClues = new HashSet<>();
        boolean[] deathInjected = {false}; ServerPlayer[] respawned = {null}; boolean[] provenanceChecked = {false};
        CancelOneDeath canceler = new CancelOneDeath(); MinecraftForge.EVENT_BUS.register(canceler);
        SentinelRuntimeProbe[] chargeProbe = {null};
        boolean[] routeChecked = {false}, bloodEarlyChecked = {false};
        boolean[] safeExitChecked = {false};
        boolean[] bloodBetweenChecked = {false}, bloodSecondChecked = {false};
        PortalPeer[] portalPeer = {null}; boolean[] portalGroupChecked = {false}, portalPending = {false}; long[] portalSince = {0}; BlockPos[] activatedPortal = {null};
        UUID[] optionalKilled = {null}; int[] priorStarDeaths = {0}; boolean[] optionalDeathChecked = {false}, optionalClearChecked = {false};
        int[] revisitStage = {0}, revisitRoom = {-1}, revisitCount = {0}; boolean[] revisitChecked = {false};
        boolean[] reconnectCheckpointChecked = {false}, spacingChecked = {false};
        int initialResults = runtime.prototypeResults().size();
        int originalPendingReturns = runtime.pendingReturns();
        long measurementStarted = System.nanoTime();
        Saodg.LOGGER.info("SAODG trial measurement START: successfulCycles={}, faultCycles=2, endurance={}, connectedPlayers={}, acceleratedGameTest=true",
                successfulRuns, endurance, server.getPlayerList().getPlayerCount());
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "saodg admin metrics");
        helper.onEachTick(() -> {
            if (!portalPending[0] && server.getTickCount() % 5 != 0 && (chargeProbe[0] == null || chargeProbe[0].done())) { return; }
            try {
                if (active[0] == null) {
                    SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set((endurance && iteration[0] < successfulRuns) || iteration[0] == 2 || settlementRecovery);
                    var lobby = runtime.createLobby(player, "trial");
                    if (iteration[0] == 0) {
                        portalPeer[0] = portalPeer(helper, origin.south()); runtime.invite(player, portalPeer[0].player());
                        runtime.joinLobby(portalPeer[0].player(), player.getUUID());
                        lobby = runtime.lobbyFor(player.getUUID()); runtime.confirm(portalPeer[0].player(), lobby.revision());
                    }
                    runtime.confirm(player, lobby.revision()); portalPending[0] = false;
                    active[0] = runtime.startLobby(player, lobby.revision(), seeds.get(iteration[0])); lastRun[0] = runtime.run(active[0]); return;
                }
                var run = runtime.run(active[0]);
                if (run != null && revisitStage[0] == 1) {
                    runtime.teleportToRoom(run, player, revisitRoom[0]); revisitStage[0] = 2; return;
                }
                if (run != null && revisitStage[0] == 2) {
                    helper.assertTrue(run.record.managed.values().stream().filter(value -> value.room() == revisitRoom[0]).count() == revisitCount[0],
                            "Returning to a completed room must not generate a second fixed roster");
                    revisitStage[0] = 0; revisitChecked[0] = true;
                }
                if (run == null) {
                    if ((endurance && iteration[0] < successfulRuns) || iteration[0] == 2) {
                        var retained = runtime.rewards().offers(player.getUUID()).stream().filter(value -> value.runId().equals(active[0])).toList();
                        helper.assertTrue(retained.size() == 2 && player.level() == helper.getLevel(), "Both personal fixed offers must survive leaving the reward chest scene");
                        var baseOffer = retained.stream().filter(value -> value.kind() == cn.saodg.domain.reward.RewardOperation.Kind.BASE).findFirst().orElseThrow();
                        var rewardChoice = baseOffer.choices().keySet().iterator().next();
                        helper.assertTrue(expectedInventory[0].equals(player.getInventory().save(new net.minecraft.nbt.ListTag())),
                                "Combat and return must preserve inventory before the explicit claim");
                        var rewardItem = lastRun[0].record.rewardProfile.equals("saodg:ruins_materials_dev")
                                ? cn.saodg.platform.forge.SaodgRegistries.RUINS_FRAGMENT.get() : cn.saodg.platform.forge.SaodgRegistries.TRIAL_TOKEN.get();
                        int itemsBefore = player.getInventory().countItem(rewardItem);
                        var applied = runtime.rewards().claim(player, baseOffer.id(), rewardChoice, baseOffer.revision());
                        helper.assertTrue(applied.status() == cn.saodg.application.RewardService.Status.APPLIED, "A completed personal reward must actually be claimable outside the dungeon");
                        helper.assertTrue(player.getInventory().countItem(rewardItem) == itemsBefore + 1,
                                "The trial base claim must actually add exactly one declared base item");
                        var inventoryAfter = player.getInventory().save(new net.minecraft.nbt.ListTag()).copy();
                        var operationAfter = runtime.rewards().operation(baseOffer.id());
                        var repeat = runtime.rewards().claim(player, baseOffer.id(), rewardChoice, operationAfter.revision());
                        helper.assertTrue(repeat.status() == cn.saodg.application.RewardService.Status.ALREADY_APPLIED && inventoryAfter.equals(player.getInventory().save(new net.minecraft.nbt.ListTag())),
                                "Repeated outside reward claim must not grant another item");
                        expectedInventory[0] = (net.minecraft.nbt.ListTag) inventoryAfter;
                    }
                    ProcessRecoveryGameTest.assertDimensionDisposed(helper, lastRun[0].record.dimensionNumber);
                    helper.assertTrue(lastRun[0].placer.ticketCount() == 0 && lastRun[0].cleanup.ticketCount() == 0, "Detached arena tickets must also be released");
                    var returned = respawned[0] == null ? player : respawned[0];
                    helper.assertTrue(returned.level() == helper.getLevel() && returned.gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                            "Every completed/aborted run must restore the original dimension and mode");
                    helper.assertTrue(runtime.pendingReturns() == originalPendingReturns, "Return marker must clear after confirmed save without deleting other offline returns");
                    helper.assertTrue(returned.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).getLong("sao_kol_balance") == 123456L,
                            "Dungeon combat must not modify the existing wallet");
                    helper.assertTrue(expectedInventory[0].equals(returned.getInventory().save(new net.minecraft.nbt.ListTag())), "Only the explicit personal claim may change inventory; later runs and death must preserve those granted items");
                    helper.assertTrue(runtime.slots().get(lastRun[0].record.slot).state() == cn.saodg.domain.instance.SlotAllocator.State.FREE
                                    && runtime.runForPlayer(player.getUUID()) == null && runtime.lobbyFor(player.getUUID()) == null
                                    && runtime.encounters().rooms(active[0]).isEmpty(),
                            "A completed cleanup must release its slot, member index, lobby and encounter rooms");
                    if (endurance) {
                        verifyEnduranceIndexes(helper, runtime, lastRun[0]);
                        Saodg.LOGGER.info("SAODG endurance cycle {}/{}: run={}, seed={}, results={}, pendingReturns={}, slot=FREE, jobTickets=0",
                                iteration[0] + 1, seeds.size(), active[0], seeds.get(iteration[0]), runtime.prototypeResults().size(), runtime.pendingReturns());
                    }
                    if (++iteration[0] == seeds.size()) {
                        helper.assertTrue(canceledChecked[0] && disappearance[0] && deathInjected[0] && respawned[0] != null && provenanceChecked[0], "All death/provenance fault paths must execute");
                        helper.assertTrue(runtime.prototypeResults().size() == initialResults + successfulRuns, "Only successful runs may produce prototype results");
                        helper.assertTrue(chargeProbe[0] != null && chargeProbe[0].done(), "The real sentinel charge probe must execute before success");
                        helper.assertTrue(routeChecked[0] && bloodEarlyChecked[0], "Blocked main gates, open side branches and early blood completion must execute");
                        helper.assertTrue(safeExitChecked[0], "The real safe-room entrance must be free while its forward exit owns the key gate");
                        helper.assertTrue(bloodBetweenChecked[0] && bloodSecondChecked[0], "Blood must retain its round wait and actually spawn the second fixed roster before opening the portal");
                        helper.assertTrue(portalGroupChecked[0], "One portal contact must actually warp both online members");
                        helper.assertTrue(optionalDeathChecked[0] && optionalClearChecked[0], "Ordinary enemy death and star-only completion must both execute");
                        helper.assertTrue(revisitChecked[0], "The fixed room roster must also be checked after a real exit and return");
                        helper.assertTrue(reconnectCheckpointChecked[0], "Exploration reconnection must restore a server-confirmed room checkpoint");
                        Saodg.LOGGER.info("SAODG trial measurement COMPLETE: successfulCycles={}, faultCycles=2, wallSeconds={}, runs={}, pendingReturns={}, acceleratedGameTest=true",
                                successfulRuns, (System.nanoTime() - measurementStarted) / 1_000_000_000.0, runtime.runs().size(), runtime.pendingReturns());
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "saodg admin metrics");
                        MinecraftForge.EVENT_BUS.unregister(canceler); server.getPlayerList().remove(returned); channel.finishAndReleaseAll();
                        keep.set(previousKeep, server); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(previousEnabled);
                        SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(previousSkills);
                        SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(previousVanilla);
                        SaodgConfig.GENERATION_TIMEOUT_TICKS.set(previousGenerationTimeout);
                        mobLoot.set(previousLoot, server);
                        SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(previousRewards);
                        SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.set(previousMaterials); helper.succeed();
                    } else { active[0] = null; }
                    return;
                }
                var level = runtime.level(run);
                if (run.record.phase == RunPhase.SETTLING) {
                    if (settlementRecovery) { ProcessRecoveryGameTest.haltSettlement(helper, run, player); return; }
                    helper.assertTrue(run.rewardChest != null && run.rewardChestEntity != null
                                    && level.getEntity(run.rewardChestEntity) instanceof cn.saodg.platform.forge.entity.DungeonRewardChest chest
                                    && !chest.isRemoved() && run.record.id.equals(chest.runId())
                                    && chest.blockPosition().equals(run.rewardChest) && level.getBlockState(run.rewardChest).isAir()
                                    && level.getBlockEntity(run.rewardChest) == null && player.level() == level,
                            "A completed run must retain the party and generate a reward chest with no shared inventory");
                    if (settlementObserved[0] < 0) { settlementObserved[0] = server.getTickCount(); return; }
                    if (server.getTickCount() - settlementObserved[0] < 20) { return; }
                    helper.assertTrue(run.record.phase == RunPhase.SETTLING, "Completion must not immediately teleport members away");
                    int resultCount = runtime.prototypeResults().size(); int offerCount = runtime.rewards().offers(player.getUUID()).size();
                    runtime.completePrototype(run, runtime.encounters().score(run));
                    helper.assertTrue(runtime.prototypeResults().size() == resultCount && runtime.rewards().offers(player.getUUID()).size() == offerCount,
                            "Repeated completion during reward viewing must not reroll offers or duplicate the result");
                    var chest = (cn.saodg.platform.forge.entity.DungeonRewardChest) level.getEntity(run.rewardChestEntity);
                    player.setPos(chest.getX(), chest.getY(), chest.getZ() + 3);
                    helper.assertTrue(runtime.settlement().interact(player, chest), "A real nearby member must open their personal reward entrance");
                    var fake = new ServerPlayer(server, level, new com.mojang.authlib.GameProfile(player.getUUID(), "reward_copy")); fake.setPos(player.position());
                    helper.assertTrue(!runtime.settlement().interact(fake, chest), "A copied UUID object must not open the settlement entrance");
                    if (iteration[0] == 0) { run.rewardUntil = server.getTickCount(); }
                    else { runtime.leave(player); }
                    settlementObserved[0] = -1; return;
                }
                if (run.record.phase == RunPhase.RETURNING || run.record.phase == RunPhase.CLEANING) {
                    if (iteration[0] < successfulRuns) {
                        helper.assertTrue(run.record.reason.isEmpty(), "Combat unexpectedly aborted: " + run.record.reason);
                        var result = runtime.prototypeResults().stream().filter(r -> r.getUUID("id").equals(run.record.id)).findFirst().orElseThrow();
                        helper.assertTrue(result.getInt("score") == 300 && result.getString("reward_status").equals((endurance || iteration[0] == 2) ? "OFFERS_PREPARED" : "NOT_IMPLEMENTED"),
                                "All objectives must score 300 and disclose whether only offers were prepared");
                        if ((endurance && iteration[0] < successfulRuns) || iteration[0] == 2) {
                            var prepared = runtime.rewards().offers(player.getUUID()).stream().filter(o -> o.runId().equals(run.record.id)).toList();
                            helper.assertTrue(prepared.size() == 2 && prepared.stream().allMatch(o -> o.state() == cn.saodg.domain.reward.RewardOperation.State.OFFERED),
                                    "A newly opted-in completed run must persist one base and one chest offer without auto-paying assets");
                        }
                        int results = runtime.prototypeResults().size(); runtime.completePrototype(run, runtime.encounters().score(run));
                        helper.assertTrue(runtime.prototypeResults().size() == results, "Duplicate completion must not duplicate the result");
                    } else if (iteration[0] == successfulRuns) {
                        helper.assertTrue(run.record.reason.startsWith("required_enemy_missing:"), "Discard must abort diagnostically");
                        helper.assertTrue(run.record.completed.size() < run.layout.rooms().size(), "Discard must not complete the room or boss");
                        verifyReview(helper, runtime, run, player, "ABORTED");
                    } else {
                        helper.assertTrue(run.record.reason.equals("party_defeated") && run.record.deaths == 1
                                        && run.record.confirmedPlayerDeaths.contains(player.getUUID()), "Confirmed player death must count exactly once and eliminate the member");
                        verifyReview(helper, runtime, run, player, "FAILED");
                        if (respawned[0] == null) {
                            respawned[0] = server.getPlayerList().respawn(player, false);
                            // The vanilla client-command handler performs this assignment after PlayerList.respawn returns.
                            respawned[0].connection.player = respawned[0];
                        }
                    }
                    return;
                }
                if (!run.record.phase.isCombatTimed()) { return; }
                if (!spacingChecked[0]) {
                    RoomSpacingGameTest.verifyGenerated(helper, runtime, run); spacingChecked[0] = true;
                }
                if (iteration[0] == successfulRuns + 1 && !deathInjected[0]) {
                    player.hurt(level.damageSources().generic(), 100000); deathInjected[0] = true; return;
                }
                if (run.record.phase == RunPhase.BOSS_ACTIVE) {
                    portalPending[0] = false;
                    var bossEntry = runtime.encounters().rooms(run.record.id).entrySet().stream().filter(e -> e.getValue().boss != null).findFirst().orElseThrow();
                    var bossState = bossEntry.getValue().boss;
                    var boss = (LivingEntity) level.getEntity(bossState.entity);
                    if (iteration[0] == 0 && !portalGroupChecked[0]) {
                        var peer = portalPeer[0].player(); var peerRoom = runtime.encounters().roomAt(run, peer.blockPosition());
                        helper.assertTrue(peer.level() == level && peerRoom != null && peerRoom.index() == bossEntry.getKey()
                                        && runtime.encounters().roomAt(run, player.blockPosition()).index() == bossEntry.getKey()
                                        && run.record.keys == 0 && run.record.bossGateOpened,
                                "One member's confirmed portal dwell must warp the other member and consume only one team key");
                        helper.assertTrue(peerRoom.origin().equals(Layout.BOSS_ARENA_ORIGIN) && peerRoom.origin().x() >= 6,
                                "Both actual players must arrive in the extra detached arena outside the exploration grid");
                        var projection = cn.saodg.platform.forge.UiSyncService.class.getDeclaredMethod("snapshot", ServerPlayer.class, String.class); projection.setAccessible(true);
                        for (var member : List.of(player, peer)) {
                            var view = ((net.minecraft.nbt.CompoundTag) projection.invoke(runtime.ui(), member, "")).getCompound("run");
                            var mapRooms = view.getList("rooms", net.minecraft.nbt.Tag.TAG_COMPOUND);
                            helper.assertTrue(view.getBoolean("boss_arena") && mapRooms.size() == 1 && mapRooms.getCompound(0).getString("kind").equals("BOSS")
                                            && view.getList("links", net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty(), "The actual party map must switch to the independent arena without drawing a corridor back to blood");
                        }
                        helper.assertTrue(!runtime.encounters().enterBossPortal(player, activatedPortal[0]) && run.record.keys == 0
                                        && run.record.managed.values().stream().filter(RunRecord.ManagedEntity::boss).count() == 1,
                                "Duplicate portal contacts cannot consume another key, start another encounter or duplicate the boss");
                        runtime.leave(peer); server.getPlayerList().remove(peer); portalPeer[0].channel().finishAndReleaseAll();
                        portalPeer[0] = null; portalGroupChecked[0] = true;
                    }
                    if (bossState.stages.phase() == SentinelStages.Phase.SEALS) {
                        killRegistered(runtime, run, player, true);
                        for (int seal = 0; seal < 2; seal++) {
                            if (!bossState.stages.seals().contains(seal)) {
                                var placed = run.layout.rooms().get(bossEntry.getKey()); var roomDefinition = run.snapshot.rooms().get(placed.definitionId());
                                click(runtime, run, player, StructurePlacer.world(run.record.slot, placed, roomDefinition, roomDefinition.bossSeals().get(seal)));
                                break;
                            }
                        }
                    } else if (boss != null && boss.isAlive()) {
                        if (iteration[0] == 0 && bossState.stages.phase() == SentinelStages.Phase.SECOND
                                && (chargeProbe[0] == null || !chargeProbe[0].done())) {
                            var sentinel = (cn.saodg.platform.forge.entity.DungeonEnemy) boss;
                            if (chargeProbe[0] == null) { chargeProbe[0] = new SentinelRuntimeProbe(helper, sentinel, player); }
                            chargeProbe[0].tick(helper, sentinel, bossState, player); return;
                        }
                        float before = boss.getHealth(); var phase = bossState.stages.phase();
                        boss.invulnerableTime = 0; boss.hurt(level.damageSources().playerAttack(player), 100000);
                        if (phase == SentinelStages.Phase.FIRST) { helper.assertTrue(boss.getHealth() >= boss.getMaxHealth() * .70F - .02F, "Burst must stop at 70% before seals"); }
                        if (phase == SentinelStages.Phase.SECOND) { helper.assertTrue(boss.getHealth() >= boss.getMaxHealth() * .35F - .02F, "Burst must stop at 35% before final phase"); }
                    }
                    return;
                }
                var current = runtime.encounters().roomAt(run, player.blockPosition());
                if (current == null) { return; }
                if (iteration[0] == 0 && !reconnectCheckpointChecked[0] && current.index() != 0 && run.record.completed.contains(current.index())) {
                    runtime.encounters().authorizedSkillLocation(run, player);
                    long revision = run.record.revision; int keys = run.record.keys;
                    runtime.loggedOut(player); runtime.loggedIn(player);
                    var checkpointRoom = runtime.encounters().roomAt(run, player.blockPosition());
                    var checkpoint = StructurePlacer.world(run.record.slot, current, run.snapshot.rooms().get(current.definitionId()),
                            run.snapshot.rooms().get(current.definitionId()).arrival());
                    helper.assertTrue(checkpointRoom != null && checkpointRoom.index() == current.index()
                                    && player.position().distanceToSqr(checkpoint.getX() + .5, checkpoint.getY(), checkpoint.getZ() + .5) < .01
                                    && run.record.keys == keys && run.record.revision == revision,
                            "Same-process logout/login callbacks must use the last trusted room arrival without resetting route progress");
                    reconnectCheckpointChecked[0] = true;
                }
                var roomState = runtime.encounters().rooms(run.record.id).get(current.index());
                if (roomState != null && roomState.encounter != null && roomState.encounter.state() != EncounterProgress.State.COMPLETED) {
                    if (current.kind() != Layout.Kind.ELITE && current.kind() != Layout.Kind.OUTPOST) { helper.assertTrue(roomState.encounter.totalWaves() == 1, "Ordinary rooms may only use one fixed batch"); }
                    if (iteration[0] == 0 && current.kind() == Layout.Kind.OUTPOST) {
                        helper.assertTrue(roomState.encounter.totalWaves() == 2, "Blood keeps its two-round encounter");
                        if (roomState.encounter.state() == EncounterProgress.State.BETWEEN_WAVES) {
                            helper.assertTrue(run.record.phase == RunPhase.EXPLORING && run.record.keys == 0 && !run.record.completed.contains(current.index()),
                                    "The first blood round must not complete the room or issue a boss key");
                            var bossLink = run.layout.links().stream().filter(Layout.Link::bossLock).findFirst().orElseThrow();
                            var port = RoomGeometry.port(Layout.port(current, bossLink.a() == current.index() ? bossLink.portA() : bossLink.portB()));
                            var bloodOrigin = cn.saodg.platform.forge.StructurePlacer.origin(run.record.slot, current);
                            if (bossLink.portal()) { bloodOrigin = bloodOrigin.offset(-port.facing().dx, 0, -port.facing().dz); }
                            for (var block : BlockPos.betweenClosed(bloodOrigin.offset(port.min().x(), port.min().y(), port.min().z()), bloodOrigin.offset(port.max().x(), port.max().y(), port.max().z()))) {
                                helper.assertTrue(!level.getBlockState(block).is(cn.saodg.platform.forge.SaodgRegistries.BLOOD_PORTAL.get()), "The boss portal must remain absent between blood rounds");
                            }
                            for (var block : runtime.encounters().bossPortalCells(run)) {
                                helper.assertTrue(level.getBlockState(block).isAir(), "The entire authored rune aperture stays empty between blood rounds");
                            }
                            var view = runtime.encounters().roomInteraction().view(player);
                            helper.assertTrue(view.getString("objective").equals("saodg.objective.wave_wait") && view.getInt("waves") == 2,
                                    "Blood must project its next round rather than a single-batch objective");
                            bloodBetweenChecked[0] = true;
                        }
                        if (roomState.encounter.wave() == 2 && roomState.encounter.state() == EncounterProgress.State.ACTIVE) {
                            var bloodDefinition = run.snapshot.rooms().get(current.definitionId());
                            int totalWaves = run.layout.rooms().stream().map(placed -> run.snapshot.rooms().get(placed.definitionId()).encounter())
                                    .filter(id -> !id.isEmpty()).mapToInt(id -> run.snapshot.encounters().get(id).waves().size()).sum();
                            int expectedBodies = run.snapshot.encounters().get(bloodDefinition.encounter()).waves().stream()
                                    .mapToInt(wave -> run.record.encounterTuning.population(wave.count(), bloodDefinition.shape().cells().size(), wave.starredCount(), totalWaves)).sum();
                            helper.assertTrue(bloodBetweenChecked[0] && run.record.managed.values().stream().filter(value -> value.room() == current.index()).count() == expectedBodies,
                                    "The second blood batch must add its allocated population after the real inter-round wait");
                            var beforePortal = cn.saodg.platform.forge.RoomSpawnPlacement.beforePortal(run.record.slot, current, bloodDefinition);
                            int checkedWave2 = 0;
                            for (var registration : run.record.managed.values()) {
                                if (registration.room() != current.index() || run.record.confirmedEnemyDeaths.contains(registration.id())) { continue; }
                                var body = level.getEntity(registration.id());
                                helper.assertTrue(body != null, "Both rune waves keep all living enemies loaded");
                                if (body.getPersistentData().getCompound("saodg").getInt("spawn_wave") == 1) {
                                    checkedWave2++;
                                    helper.assertTrue(beforePortal.test(body.blockPosition()), "Second rune wave spawns all stars and ordinary enemies before the portal: " + body.blockPosition());
                                }
                            }
                            helper.assertTrue(checkedWave2 > 0, "Second rune wave must have spawned its enemies before the portal");
                            bloodSecondChecked[0] = true;
                        }
                    }
                    if (iteration[0] == 0 && !optionalDeathChecked[0] && roomState.encounter.state() == EncounterProgress.State.ACTIVE) {
                        if (optionalKilled[0] == null) {
                            var normal = run.record.managed.values().stream().filter(value -> value.room() == current.index() && !value.required()).findFirst().orElseThrow();
                            optionalKilled[0] = normal.id(); priorStarDeaths[0] = roomState.encounter.confirmed().size();
                            var target = (LivingEntity) level.getEntity(normal.id()); target.invulnerableTime = 0; target.hurt(level.damageSources().playerAttack(player), 100000); return;
                        }
                        helper.assertTrue(run.record.confirmedEnemyDeaths.contains(optionalKilled[0]) && roomState.encounter.confirmed().size() == priorStarDeaths[0]
                                        && !run.record.completed.contains(current.index()), "An ordinary kill must confirm its real death without advancing the starred room objective");
                        optionalDeathChecked[0] = true;
                    }
                    if (iteration[0] == 0 && !routeChecked[0]) {
                        var mainDoor = run.bloodRoute.keySources().entrySet().stream().filter(entry -> entry.getValue() == current.index()
                                && (run.layout.links().get(entry.getKey()).a() == current.index() || run.layout.links().get(entry.getKey()).b() == current.index())).findFirst();
                        if (mainDoor.isPresent()) {
                            int door = mainDoor.get().getKey(); int before = run.record.openedRouteDoors.size();
                            useRouteDoor(helper, runtime, run, player, door, current.index());
                            helper.assertTrue(runtime.encounters().isLinkLocked(run, run.layout.links().get(door)) && run.record.openedRouteDoors.size() == before,
                                    "A door cannot open or spend a key before the current main room clears");
                            for (int link = 0; link < run.layout.links().size(); link++) {
                                if (!run.layout.links().get(link).bossLock() && !run.bloodRoute.keySources().containsKey(link)) {
                                    helper.assertTrue(!runtime.encounters().isLinkLocked(run, run.layout.links().get(link)), "Side branches stay open during active combat");
                                }
                            }
                            routeChecked[0] = true;
                        }
                    }
                    var required = roomState.encounter.required().stream().filter(id -> !run.record.confirmedEnemyDeaths.contains(id)).findFirst();
                    if (required.isPresent() && !(iteration[0] == successfulRuns && disappearance[0])) {
                        var actualEnemy = level.getEntity(required.get());
                        helper.assertTrue(run.record.vanillaEnemies && actualEnemy != null
                                        && (cn.saodg.platform.forge.RoomEnemyTypes.matchesVanilla(actualEnemy)
                                            || cn.saodg.platform.forge.RoomEnemyTypes.matchesSupport(actualEnemy)
                                            || actualEnemy.getType() == cn.saodg.platform.forge.SaodgRegistries.ENEMY.get()
                                                && actualEnemy.getClass() == cn.saodg.platform.forge.entity.DungeonEnemy.class)
                                        && runtime.isRegisteredEnemy(run, actualEnemy)
                                        && net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(actualEnemy.getType()).toString().equals(run.record.managed.get(required.get()).entityType()),
                                "Waves must use exact approved vanilla/support bodies or the small-body fallback, with their frozen managed identity");
                        helper.assertTrue(actualEnemy.hasCustomName() && actualEnemy.getCustomName().getString().startsWith("★"), "Required enemies must visibly carry their star marker");
                    }
                    if (iteration[0] == successfulRuns && !disappearance[0] && required.isPresent()) {
                        level.getEntity(required.get()).discard(); disappearance[0] = true; return;
                    }
                    if (disappearance[0] && iteration[0] == successfulRuns) { return; }
                    if (iteration[0] == 0 && !canceler.canceled && required.isPresent()) {
                        var registered = (LivingEntity) level.getEntity(required.get());
                        var impostor = cn.saodg.platform.forge.SaodgRegistries.ENEMY.get().create(level);
                        impostor.getPersistentData().put("saodg", registered.getPersistentData().getCompound("saodg").copy());
                        helper.assertTrue(!cn.saodg.api.SaodgApi.isManaged(impostor), "Copied managed NBT must not grant authoritative registration");
                        var stranger = new ServerPlayer(server, level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "stranger"));
                        float before = registered.getHealth();
                        helper.assertTrue(!registered.hurt(level.damageSources().playerAttack(stranger), 2) && registered.getHealth() == before,
                                "Unregistered attacker must not damage a managed encounter");
                        provenanceChecked[0] = true;
                        canceler.entity = required.get(); canceledEntity[0] = required.get();
                        var enemy = (LivingEntity) level.getEntity(required.get()); enemy.invulnerableTime = 0;
                        enemy.hurt(level.damageSources().playerAttack(player), 100000); cancelTick[0] = server.getTickCount(); return;
                    }
                    if (canceler.canceled && !canceledChecked[0]) {
                        if (server.getTickCount() < cancelTick[0] + 2) { return; }
                        helper.assertTrue(!run.record.confirmedEnemyDeaths.contains(canceledEntity[0]) && level.getEntity(canceledEntity[0]).isAlive(),
                                "Late-canceled death and restored health must not produce a kill fact");
                        canceledChecked[0] = true;
                    }
                    killRegistered(runtime, run, player, false); return;
                }
                var roomDefinition = run.snapshot.rooms().get(current.definitionId());
                if (current.kind() == Layout.Kind.OUTPOST && run.record.completed.contains(current.index())) {
                    helper.assertTrue(run.record.phase == RunPhase.BOSS_READY && run.record.keys == 1 && !run.record.pendingKeys.containsKey(current.index()),
                            "The final confirmed rune star opens the portal before any key pickup tick");
                    for (var at : runtime.encounters().bossPortalCells(run)) {
                        helper.assertTrue(runtime.encounters().isBossPortal(run, at), "Final star death immediately activates the complete rune portal");
                    }
                }
                if (iteration[0] == 0 && current.kind() == Layout.Kind.SAFE && !safeExitChecked[0]) {
                    int position = run.bloodRoute.rooms().indexOf(current.index()); int previousRoom = run.bloodRoute.rooms().get(position - 1);
                    var entranceLink = run.layout.links().stream().filter(link -> link.a() == previousRoom && link.b() == current.index() || link.b() == previousRoom && link.a() == current.index()).findFirst().orElseThrow();
                    var exitGate = run.bloodRoute.keySources().entrySet().stream().filter(entry -> entry.getValue() == previousRoom).findFirst().orElseThrow();
                    var exitLink = run.layout.links().get(exitGate.getKey());
                    helper.assertTrue(!runtime.encounters().isLinkLocked(run, entranceLink) && !run.bloodRoute.keySources().containsKey(run.layout.links().indexOf(entranceLink))
                                    && (exitLink.a() == current.index() || exitLink.b() == current.index()) && runtime.encounters().isLinkLocked(run, exitLink),
                            "The previous combat key must lock only the safe-room forward exit, never its entrance");
                    safeExitChecked[0] = true;
                }
                if (iteration[0] == 0 && !optionalClearChecked[0] && roomState != null && roomState.encounter != null && roomState.encounter.state() == EncounterProgress.State.COMPLETED) {
                    helper.assertTrue(run.record.managed.values().stream().filter(value -> value.room() == current.index() && !value.required())
                                    .anyMatch(value -> level.getEntity(value.id()) instanceof LivingEntity normal && normal.isAlive()),
                            "Clearing all starred targets must complete the room while ordinary enemies are still alive");
                    optionalClearChecked[0] = true;
                    revisitRoom[0] = current.index(); revisitCount[0] = (int) run.record.managed.values().stream().filter(value -> value.room() == current.index()).count();
                    runtime.teleportToRoom(run, player, 0); revisitStage[0] = 1; return;
                }
                for (int i = 0; i < roomDefinition.secrets().size(); i++) {
                    if (!run.record.secrets.contains(current.index() + ":" + i)) {
                        int selected = i; var scene = roomDefinition.secretScenes().stream().filter(value -> value.index() == selected).findFirst().orElse(null);
                        String clueId = run.record.id + ":" + current.index() + ":" + i;
                        if (scene != null && !readSecretClues.contains(clueId)) {
                            click(runtime, run, player, StructurePlacer.world(run.record.slot, current, roomDefinition, scene.clue()));
                            readSecretClues.add(clueId); return;
                        }
                        BlockPos marker = StructurePlacer.world(run.record.slot, current, roomDefinition, roomDefinition.secrets().get(i));
                        click(runtime, run, player, marker); return;
                    }
                }
                var math = run.record.mathChallenges.get(current.index());
                if (math != null && !math.completed()) {
                    var at = StructurePlacer.world(run.record.slot, current, roomDefinition, roomDefinition.mathNpc()).offset(0,0,2);
                    player.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+.5,180,0); runtime.encounters().authorizedSkillLocation(run,player);
                    runtime.encounters().math().action(player,run.record.id,current.index(),math.revision(),""+math.questions().get(math.question()).answer()); return;
                }
                if (roomState != null && roomState.puzzle != null && !roomState.puzzle.completed()) {
                    var puzzle = roomState.puzzle; int control;
                    if (puzzle.type().equals("light")) {
                        control = 0; while (control < 3 && puzzle.mirrors().get(control) == (control == 2 ? 1 : 0)) { control++; }
                        helper.assertTrue(control < 3, "Unsolved light puzzle must have a valid mirror rotation");
                    } else if (puzzle.statePuzzle()) {
                        var goal = stateGoal(puzzle); control = 0;
                        while (control < 3 && puzzle.controlValues().get(control).equals(goal.get(control))) { control++; }
                        if (puzzle.type().equals("circuit") && puzzle.controlValues().get(2) == 1) { control = 2; }
                        helper.assertTrue(control < 3, "Unsolved state puzzle must still have a valid control move");
                    } else { control = puzzle.sequence().get(puzzle.progress()); }
                    Point point = roomDefinition.controls().get(control);
                    click(runtime, run, player, StructurePlacer.world(run.record.slot, current, roomDefinition, point)); return;
                }
                if (iteration[0] == 0 && !bloodEarlyChecked[0] && run.record.phase == RunPhase.BOSS_READY) {
                    helper.assertTrue(run.layout.rooms().stream().anyMatch(room -> room.kind() != Layout.Kind.BOSS
                                    && !run.bloodRoute.rooms().contains(room.index()) && !run.record.completed.contains(room.index())),
                            "Blood completion must not require clearing optional side rooms"); bloodEarlyChecked[0] = true;
                }
                if (!run.record.pendingKeys.isEmpty()) { return; }
                var target = iteration[0] == 0 ? run.bloodRoute.rooms().stream().map(index -> run.layout.rooms().get(index))
                        .filter(room -> !run.record.completed.contains(room.index())).findFirst() : java.util.Optional.<Layout.PlacedRoom>empty();
                if (target.isEmpty()) { target = run.layout.rooms().stream().filter(r -> r.kind() != Layout.Kind.BOSS && !run.record.completed.contains(r.index())).findFirst(); }
                if (target.isEmpty()) {
                    helper.assertTrue(run.record.phase == RunPhase.BOSS_READY && run.record.keys == 1, "Completed outpost must award one shared key");
                    if (portalPending[0]) {
                        long elapsed = server.getTickCount() - portalSince[0];
                        if (iteration[0] == 0) {
                            if (elapsed == 10) {
                                var bloodRoom = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
                                runtime.teleportToRoom(run, player, bloodRoom.index());
                            }
                            if (elapsed == 20) {
                                player.setShiftKeyDown(true);
                                var at = activatedPortal[0]; player.teleportTo(level, at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
                            }
                            if (elapsed == 30) {
                                player.setShiftKeyDown(false);
                                var peer = portalPeer[0].player();
                                var bloodRoom = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
                                runtime.teleportToRoom(run, peer, bloodRoom.index()); runtime.encounters().authorizedSkillLocation(run, peer);
                                var at = activatedPortal[0]; peer.teleportTo(level, at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
                            }
                            if (elapsed < 90) {
                                helper.assertTrue(run.record.keys == 1 && !run.record.bossGateOpened,
                                        "Leaving and sneaking must cancel prior contact without spending the team key");
                            }
                        } else if (elapsed < 60) {
                            helper.assertTrue(run.record.keys == 1 && !run.record.bossGateOpened, "Brief contact must never transfer the party");
                        }
                        // Embedded peers have no incoming movement packets. A zero-distance engine move
                        // executes real block contact callbacks without adding AI/knockback travel to this fixture.
                        player.move(net.minecraft.world.entity.MoverType.SELF, net.minecraft.world.phys.Vec3.ZERO);
                        if (portalPeer[0] != null) {
                            portalPeer[0].player().move(net.minecraft.world.entity.MoverType.SELF, net.minecraft.world.phys.Vec3.ZERO);
                        }
                        helper.assertTrue(elapsed < 140, "Continuous portal contact must transfer after the confirmation delay; player="
                                + player.position() + ", portal=" + activatedPortal[0] + ", actionable=" + runtime.canAct(player.getUUID())); return;
                    }
                    var blood = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
                    var bossLink = run.layout.links().stream().filter(Layout.Link::bossLock).findFirst().orElseThrow();
                    var port = RoomGeometry.port(Layout.port(blood, bossLink.a() == blood.index() ? bossLink.portA() : bossLink.portB()));
                    runtime.teleportToRoom(run, player, blood.index());
                    runtime.encounters().authorizedSkillLocation(run, player);
                    helper.assertTrue(runtime.encounters().legalPosition(run, player), "Trusted fixture teleport must establish the blood-room checkpoint before testing readiness");
                    long portalRevision = run.record.revision;
                    boolean legacyReadyRejected = false;
                    String legacyReadyReason = "no rejection";
                    try { runtime.encounters().readyBoss(player, portalRevision); }
                    catch (IllegalStateException expected) { legacyReadyReason = expected.getMessage(); legacyReadyRejected = "saodg.boss.portal_only".equals(legacyReadyReason); }
                    helper.assertTrue(legacyReadyRejected && run.record.phase == RunPhase.BOSS_READY && run.record.keys == 1
                                    && !run.record.bossGateOpened && run.record.revision == portalRevision,
                            "Legacy command/packet readiness cannot consume the blood key or start a remote party transfer: " + legacyReadyReason);
                    var base = StructurePlacer.origin(run.record.slot, blood);
                    if (bossLink.portal()) { base = base.offset(-port.facing().dx, 0, -port.facing().dz); }
                    var portal = base.offset((port.min().x() + port.max().x()) / 2, port.min().y(), (port.min().z() + port.max().z()) / 2);
                    if (!runtime.encounters().bossPortalCells(run).isEmpty()) {
                        portal = runtime.encounters().bossPortalCells(run).stream().min(java.util.Comparator.<BlockPos>comparingInt(at -> at.getY()).thenComparingInt(at -> at.getX()).thenComparingInt(at -> at.getZ())).orElseThrow();
                        for (var block : runtime.encounters().bossPortalCells(run)) {
                            helper.assertTrue(level.getBlockState(block).is(cn.saodg.platform.forge.SaodgRegistries.BLOOD_PORTAL.get())
                                    && runtime.encounters().isBossPortal(run, block), "Blood completion fills and identifies the whole authored pointed portal mask");
                        }
                    }
                    helper.assertTrue(level.getBlockState(portal).is(cn.saodg.platform.forge.SaodgRegistries.BLOOD_PORTAL.get()), "Blood completion must place a real portal in its declared exit");
                    var bloodDef = run.snapshot.rooms().get(blood.definitionId());
                    var backstop = bloodDef.portalScene() == null
                            ? portal.relative(net.minecraft.core.Direction.fromDelta(port.facing().dx, 0, port.facing().dz))
                            : StructurePlacer.world(run.record.slot, blood, bloodDef,
                                    bloodDef.shape().cellSize() == 48 ? new Point(23, 6, 46)
                                            : new Point(bloodDef.shape().cellSize() / 2, bloodDef.arrival().y() + 1, 0));
                    helper.assertTrue(bossLink.portal() && !level.getBlockState(backstop).getCollisionShape(level, backstop).isEmpty(),
                            "The teleport-only blood portal must retain a solid backstop instead of a walkable corridor into empty space");
                    var forgedMember = new ServerPlayer(server, level, new com.mojang.authlib.GameProfile(player.getUUID(), "portal_copy"));
                    forgedMember.setPos(portal.getX() + .5, portal.getY(), portal.getZ() + .5);
                    helper.assertTrue(!runtime.encounters().enterBossPortal(forgedMember, portal) && run.record.keys == 1 && run.record.phase == RunPhase.BOSS_READY,
                            "A copied member UUID without the actual online player object cannot trigger the party portal");
                    activatedPortal[0] = portal;
                    player.teleportTo(level, portal.getX() + .5 - port.facing().dx * 2, portal.getY(), portal.getZ() + .5 - port.facing().dz * 2, 0, 0);
                    player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, net.minecraft.world.phys.Vec3.atCenterOf(portal.above()));
                    helper.assertTrue(runtime.encounters().roomInteraction().view(player).getCompound("focus").getString("label").equals("saodg.focus.boss_portal"),
                            "Aiming at the real non-colliding portal must warn before entering it");
                    var obstruction = portal.offset(-port.facing().dx, 1, -port.facing().dz); var previousBlock = level.getBlockState(obstruction);
                    try {
                        level.setBlock(obstruction, Blocks.STONE_BRICKS.defaultBlockState(), 2);
                        helper.assertTrue(!runtime.encounters().roomInteraction().view(player).getCompound("focus").getString("label").equals("saodg.focus.boss_portal"),
                                "Portal warnings must not see through a solid intervening wall");
                    } finally { level.setBlock(obstruction, previousBlock, 2); }
                    helper.assertTrue(run.record.phase == RunPhase.BOSS_READY && run.record.revision == portalRevision && run.record.keys == 1,
                            "Looking at the portal must not consume the key or start the party transfer");
                    player.move(net.minecraft.world.entity.MoverType.SELF, new net.minecraft.world.phys.Vec3(port.facing().dx * 2, 0, port.facing().dz * 2));
                    portalPending[0] = true; portalSince[0] = server.getTickCount();
                } else if (target.get().index() != current.index()) {
                    int step = nextStep(run.layout, current.index(), target.get().index());
                    int fromRoom = current.index();
                    int door = java.util.stream.IntStream.range(0, run.layout.links().size()).filter(index -> {
                        var link = run.layout.links().get(index); return link.a() == fromRoom && link.b() == step || link.b() == fromRoom && link.a() == step;
                    }).findFirst().orElseThrow();
                    if (runtime.encounters().isLinkLocked(run, run.layout.links().get(door))) {
                        int before = run.record.openedRouteDoors.size(); useRouteDoor(helper, runtime, run, player, door, fromRoom);
                        helper.assertTrue(!runtime.encounters().isLinkLocked(run, run.layout.links().get(door)) && run.record.openedRouteDoors.size() == before + 1,
                                "Cleared main room grants one key; actual door interaction consumes it once");
                    }
                    runtime.teleportToRoom(run, player, step);
                }
            } catch (Exception error) {
                keep.set(previousKeep, server); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(previousEnabled); MinecraftForge.EVENT_BUS.unregister(canceler);
                SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(previousSkills);
                SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(previousVanilla);
                SaodgConfig.GENERATION_TIMEOUT_TICKS.set(previousGenerationTimeout);
                mobLoot.set(previousLoot, server);
                SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(previousRewards);
                SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.set(previousMaterials);
                throw new GameTestAssertException("Combat integration iteration " + iteration[0] + " failed: " + error);
            }
        });
    }

    private static void verifyEnduranceIndexes(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun closed) throws Exception {
        for (String name : List.of("playerRuns", "entityRuns")) {
            var field = InstanceService.class.getDeclaredField(name); field.setAccessible(true);
            var index = (Map<?, ?>) field.get(runtime);
            helper.assertTrue(!index.containsValue(closed.record.id), "Closed run retained in " + name);
        }
        for (String name : List.of("reconnectUntil", "pendingRespawns")) {
            var field = InstanceService.class.getDeclaredField(name); field.setAccessible(true);
            var index = (Map<?, ?>) field.get(runtime);
            helper.assertTrue(closed.record.members.stream().noneMatch(index::containsKey), "Closed member retained in " + name);
        }
    }

    record PortalPeer(ServerPlayer player, io.netty.channel.embedded.EmbeddedChannel channel) {}
    static PortalPeer portalPeer(GameTestHelper helper, BlockPos home) throws Exception {
        var server = helper.getLevel().getServer();
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("portal-peer", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "saodg_portal"));
        server.getPlayerList().placeNewPlayer(connection, player);
        helper.getLevel().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2);
        helper.getLevel().setBlock(home, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
        player.teleportTo(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5, 0, 0); player.setGameMode(GameType.CREATIVE);
        return new PortalPeer(player, channel);
    }
    private static void useRouteDoor(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer player, int index, int from) throws Exception {
        var link = run.layout.links().get(index); var room = run.layout.rooms().get(from);
        var port = RoomGeometry.doorway(Layout.port(room, link.a() == from ? link.portA() : link.portB()), link.portal());
        var origin = StructurePlacer.origin(run.record.slot, room);
        var target = origin.offset((port.min().x() + port.max().x()) / 2, port.min().y() + 1, (port.min().z() + port.max().z()) / 2);
        var level = runtime.level(run);
        helper.assertTrue(level.getBlockState(target).is(Blocks.COAL_BLOCK), "A main gate must use coal blocks, distinct from stone-brick sealed walls");
        player.teleportTo(level, target.getX() + .5 - port.facing().dx * 2, origin.getY() + port.min().y(), target.getZ() + .5 - port.facing().dz * 2, 0, 0);
        helper.assertTrue(runtime.encounters().interact(player, target), "The actual reachable gate must handle right-click");
        int after = run.record.openedRouteDoors.size(); runtime.encounters().interact(player, target);
        helper.assertTrue(run.record.openedRouteDoors.size() == after, "Duplicate or offhand door use cannot spend another key");
        var beforeMove = player.position(); boolean closed = runtime.encounters().isLinkLocked(run, link);
        player.move(net.minecraft.world.entity.MoverType.SELF, new net.minecraft.world.phys.Vec3(port.facing().dx * 4, 0, port.facing().dz * 4));
        var actualRoom = runtime.encounters().roomAt(run, player.blockPosition());
        helper.assertTrue(actualRoom != null && (closed ? actualRoom.index() == from && player.position().distanceTo(beforeMove) < 2
                        : actualRoom.index() != from && player.position().distanceTo(beforeMove) > 3.9),
                "Native entity collision must block a closed gate and permit passage through both opened structure planes");
        player.teleportTo(level, beforeMove.x, beforeMove.y, beforeMove.z, 0, 0); player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
    }
    private static void killRegistered(InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer player, boolean onlyAdds) {
        var level = runtime.level(run);
        var current = runtime.encounters().roomAt(run, player.blockPosition());
        for (var registration : new ArrayList<>(run.record.managed.values())) {
            if (registration.boss() || !registration.required() || current == null || registration.room() != current.index() || run.record.confirmedEnemyDeaths.contains(registration.id())) { continue; }
            var entity = level.getEntity(registration.id());
            if (entity instanceof LivingEntity living && living.isAlive()) {
                living.invulnerableTime = 0;
                var arrow = new net.minecraft.world.entity.projectile.Arrow(level, player);
                arrow.pickup = net.minecraft.world.entity.projectile.AbstractArrow.Pickup.DISALLOWED;
                arrow.setNoGravity(true);
                if (!level.addFreshEntity(arrow) || !runtime.projectiles().canHit(arrow, living)) {
                    throw new IllegalStateException("Fixture arrow must have a real observed birth and authoritative projectile lease");
                }
                // This fixture injects impact, not flight physics. Retain real provenance and the normal damage/death event chain.
                living.hurt(level.damageSources().arrow(arrow, player), 100000);
                arrow.discard();
            }
        }
    }
    private static void verifyReview(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer player, String outcome) throws Exception {
        var matches = runtime.resultSummaries(player.getUUID(), 100).stream().map(value -> (net.minecraft.nbt.CompoundTag) value)
                .filter(value -> value.getUUID("id").equals(run.record.id)).toList();
        helper.assertTrue(matches.size() == 1 && matches.get(0).getString("outcome").equals(outcome), "Each failed/aborted run needs exactly one correctly classified review");
        var review = matches.get(0);
        helper.assertTrue(!review.contains("score") && !review.contains("grade") && !review.getBoolean("clear_certified")
                        && !review.getCompound("participation").getBoolean("eligible") && review.getCompound("progress").getBoolean("known"),
                "A review contains progress, never a grade, clear certificate or success qualification");
        helper.assertTrue(runtime.rewards().offers(player.getUUID()).stream().noneMatch(value -> value.runId().equals(run.record.id))
                        && runtime.rewards().facts().stream().noneMatch(value -> value.runId().equals(run.record.id)), "Failed/aborted reviews cannot create reward offers or success facts");
        runtime.fail(run.record.id, "hard_timeout"); runtime.abort(run.record.id, "duplicate_review_probe");
        helper.assertTrue(runtime.resultSummaries(player.getUUID(), 100).stream().map(value -> (net.minecraft.nbt.CompoundTag) value)
                .filter(value -> value.getUUID("id").equals(run.record.id)).allMatch(review::equals), "Duplicate terminal callbacks cannot rewrite the frozen review");
    }
    static void click(InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer player, BlockPos marker) throws Exception {
        var level = runtime.level(run);
        var clue = level.getEntitiesOfClass(cn.saodg.platform.forge.entity.DungeonMarker.class, new net.minecraft.world.phys.AABB(marker).inflate(2),
                        entity -> entity.blockPosition().equals(marker) && entity.getTags().contains("saodg_secret_clue")
                                && entity.getPersistentData().hasUUID("run") && run.record.id.equals(entity.getPersistentData().getUUID("run")))
                .stream().findFirst().orElse(null);
        java.util.function.BooleanSupplier canReach = () -> clue == null ? runtime.encounters().roomInteraction().reachable(player, marker)
                : player.distanceToSqr(clue) <= 25 && player.hasLineOfSight(clue);
        boolean reachable = false;
        double[][] approaches = {{0, 0, 1.75}, {1.75, 0, 0}, {0, 0, -1.75}, {-1.75, 0, 0}, {0, 1, 0}};
        for (var approach : approaches) {
            double x = marker.getX() + .5 + approach[0], y = marker.getY() + approach[1], z = marker.getZ() + .5 + approach[2];
            if (!cn.saodg.platform.forge.ReturnLocation.safe(level, x, y, z)) { continue; }
            player.teleportTo(level, x, y, z, 0, 0);
            if (canReach.getAsBoolean()) { reachable = true; break; }
        }
        // Rotated furnishings can require a diagonal or half-step approach.
        // Keep the real collision, room boundary, sight and server reach checks.
        for (int dx = -6; dx <= 6 && !reachable; dx++) {
            for (int dz = -6; dz <= 6 && !reachable; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    double x = marker.getX() + .5 + dx * .5, y = marker.getY() + dy * .5, z = marker.getZ() + .5 + dz * .5;
                    if (!cn.saodg.platform.forge.ReturnLocation.safe(level, x, y, z)
                            || runtime.encounters().roomAt(run, BlockPos.containing(x, y, z)) != runtime.encounters().roomAt(run, marker)) { continue; }
                    player.teleportTo(level, x, y, z, 0, 0);
                    if (canReach.getAsBoolean()) { reachable = true; break; }
                }
            }
        }
        if (!reachable) { throw new IllegalStateException("No safe visible approach to the actual control at " + marker); }
        if (clue != null) {
            if (!runtime.encounters().secrets().clue(player, clue)) { throw new IllegalStateException("Expected a genuine owned clue interaction at " + marker); }
            return;
        }
        if (!runtime.encounters().interact(player, marker)) {
            var actual = runtime.encounters().roomAt(run, player.blockPosition());
            throw new IllegalStateException("expected controlled interaction at " + marker + "; room=" + (actual == null ? -1 : actual.index())
                    + "; hp=" + player.getHealth() + "; canAct=" + runtime.canAct(player.getUUID()) + "; legal=" + runtime.encounters().legalPosition(run, player)
                    + "; reachable=" + runtime.encounters().roomInteraction().reachable(player, marker) + "; target=" + level.getBlockState(marker) + "; phase=" + run.record.phase);
        }
    }
    private static List<Integer> stateGoal(cn.saodg.domain.puzzle.PuzzleProgress puzzle) {
        if (puzzle.type().equals("circuit")) { return List.of(0, 1, 0); }
        if (puzzle.type().equals("flow")) {
            return List.of(puzzle.targetValues().indexOf(1), puzzle.targetValues().indexOf(2), puzzle.targetValues().indexOf(3));
        }
        for (int a = 0; a < 4; a++) { for (int b = 0; b < 4; b++) { for (int c = 0; c < 4; c++) {
            if (2 * a + 3 * b + 5 * c == puzzle.targetValues().get(0)) { return List.of(a, b, c); }
        } } }
        throw new IllegalStateException("No attainable physical balance target");
    }
    private static int nextStep(Layout layout, int from, int goal) {
        Map<Integer, Integer> parent = new HashMap<>(); ArrayDeque<Integer> queue = new ArrayDeque<>(); parent.put(from, -1); queue.add(from);
        while (!queue.isEmpty()) {
            int current = queue.remove();
            for (var link : layout.links()) {
                if (link.bossLock()) { continue; }
                int neighbor = link.a() == current ? link.b() : link.b() == current ? link.a() : -1;
                if (neighbor >= 0 && !parent.containsKey(neighbor)) { parent.put(neighbor, current); queue.add(neighbor); }
            }
        }
        int at = goal; while (parent.get(at) != from) { at = parent.get(at); } return at;
    }
}
