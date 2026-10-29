package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Explicit isolated two-process experiment. Never registered by the normal saodg namespace suite. */
@GameTestHolder("saodg_recovery")
@PrefixGameTestTemplate(false)
public final class ProcessRecoveryGameTest {
    record Actor(ServerPlayer player, io.netty.channel.embedded.EmbeddedChannel channel) {}

    @GameTest(template = "empty", timeoutTicks = 4000)
    public static void interruptedInstanceReturnsMemberAndReleasesOnlyItsSlot(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var directory = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getParent();
        if (!directory.getFileName().toString().startsWith("gameTestServer-recovery-")) {
            throw new IllegalStateException("Recovery experiment requires its dedicated gameTestServer-recovery-* directory");
        }
        var marker = new AtomicNbtStore(directory.resolve("recovery-fixture.nbt"));
        String stage = System.getProperty("saodg.recoveryStage", "");
        if (java.util.Set.of("reward_receipt", "reward_intent", "reward_unsaved", "reward_response").contains(System.getProperty("saodg.recoveryCheckpoint", "")) && stage.equals("recover")) {
            RewardClaimRecoveryFixture.verify(helper, marker, directory); return;
        }
        if ("transfer".equals(System.getProperty("saodg.recoveryCheckpoint"))) {
            if (stage.equals("crash")) { TransferRecoveryFixture.prepare(helper, marker, directory); }
            else if (stage.equals("recover")) { TransferRecoveryFixture.verify(helper, marker, directory); }
            else { throw new IllegalStateException("Explicit crash/recover stage required"); }
            return;
        }
        if (preparingSettlement()) {
            if (marker.load() != null || Files.exists(directory.resolve("recovery-passed.json"))) { throw new IllegalStateException("Never overwrite an existing recovery experiment"); }
            CombatGameTest.threePuzzleRunsAndBossThresholdsThroughActualService(helper);
        }
        else if (stage.equals("crash")) { prepareAndHalt(helper, marker, directory); }
        else if (stage.equals("recover")) { verifyRecovery(helper, marker, directory); }
        else { throw new IllegalStateException("Explicit crash/recover stage required"); }
    }

    public static boolean preparingSettlement() {
        return "crash".equals(System.getProperty("saodg.recoveryStage"))
                && java.util.Set.of("settlement", "reward_receipt", "reward_intent", "reward_unsaved", "reward_response").contains(System.getProperty("saodg.recoveryCheckpoint", ""));
    }
    public static void haltSettlement(GameTestHelper helper, InstanceService.RuntimeRun run, ServerPlayer player) throws Exception {
        if (java.util.Set.of("reward_receipt", "reward_intent", "reward_unsaved", "reward_response").contains(System.getProperty("saodg.recoveryCheckpoint", ""))) {
            RewardClaimRecoveryFixture.claimAndHalt(helper, run, player); return;
        }
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var directory = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getParent();
        if (!preparingSettlement() || !directory.getFileName().toString().startsWith("gameTestServer-recovery-")) { throw new IllegalStateException("Settlement halt requires its explicit isolated experiment"); }
        helper.assertTrue(run.record.phase == cn.saodg.domain.run.RunPhase.SETTLING && run.rewardChest != null
                        && server.getLevel(InstanceServiceDimension.KEY).getBlockState(run.rewardChest).is(cn.saodg.platform.forge.SaodgRegistries.REWARD_CHEST.get()),
                "The crash must follow actual boss completion and reward chest placement");
        var fixture = new CompoundTag(); fixture.putBoolean("settlement", true); fixture.putUUID("player", player.getUUID()); fixture.putUUID("run", run.record.id); fixture.putInt("slot", run.record.slot);
        fixture.put("home", new ReturnLocation(helper.getLevel().dimension(), 1000.5, 70, 1000.5, 0, 0, GameType.CREATIVE).save());
        var offers = new net.minecraft.nbt.ListTag();
        runtime.rewards().offers(player.getUUID()).stream().filter(value -> value.runId().equals(run.record.id)).sorted(java.util.Comparator.comparing(value -> value.id().toString()))
                .forEach(value -> offers.add(cn.saodg.infrastructure.persistence.RewardCodec.operation(value)));
        helper.assertTrue(offers.size() == 2, "The actual successful run must freeze both personal offers before interruption"); fixture.put("offers", offers);
        var arena = run.layout.rooms().stream().filter(room -> room.kind() == cn.saodg.domain.layout.Layout.Kind.BOSS).findFirst().orElseThrow();
        var origin = cn.saodg.platform.forge.StructurePlacer.origin(run.record.slot, arena);
        fixture.putInt("arena_x", origin.getX()); fixture.putInt("arena_y", origin.getY()); fixture.putInt("arena_z", origin.getZ()); fixture.putInt("arena_height", run.snapshot.rooms().get(arena.definitionId()).height());
        runtime.checkpoint(); server.saveEverything(false, true, true);
        new AtomicNbtStore(directory.resolve("recovery-fixture.nbt")).save(fixture);
        Files.writeString(directory.resolve("recovery-prepared.json"), "{\"run\":\"" + run.record.id + "\",\"player\":\"" + player.getUUID() + "\"}");
        System.out.println("SAODG_RECOVERY_CRASH_READY " + run.record.id); System.out.flush(); Runtime.getRuntime().halt(73);
    }

    static Actor login(MinecraftServer server, UUID id) throws Exception {
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("recovery-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, server.overworld(), new com.mojang.authlib.GameProfile(id, "recovery_" + id.toString().substring(0, 7)));
        server.getPlayerList().placeNewPlayer(connection, player); return new Actor(player, channel);
    }

    private static void prepareAndHalt(GameTestHelper helper, AtomicNbtStore marker, Path directory) throws Exception {
        if (marker.load() != null || Files.exists(directory.resolve("recovery-passed.json"))) { throw new IllegalStateException("Never overwrite an existing recovery experiment"); }
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        helper.assertTrue(runtime.runs().isEmpty() && runtime.pendingReturns() == 0, "Crash stage requires a new private world");
        SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
        SaodgConfig.GENERATION_TIMEOUT_TICKS.set(1800);
        helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        var actor = login(server, UUID.randomUUID()); var player = actor.player();
        // Remain outside GameTest's reused structure area on the second process.
        BlockPos home = new BlockPos(1000, 70, 1000);
        helper.getLevel().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2);
        helper.getLevel().setBlock(home, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
        player.teleportTo(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5, 27, 13); player.setGameMode(GameType.CREATIVE);
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 3));
        var persisted = player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        persisted.putLong("sao_kol_balance", 456789L); player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
        ReturnLocation original = ReturnLocation.capture(player);
        server.saveEverything(false, true, true);
        var lobby = runtime.createLobby(player, "trial"); runtime.confirm(player, lobby.revision());
        UUID runId = runtime.startLobby(player, lobby.revision(), 88413); int slot = runtime.run(runId).record.slot;
        boolean generation = "generation".equals(System.getProperty("saodg.recoveryCheckpoint"));
        boolean cleanup = "cleanup".equals(System.getProperty("saodg.recoveryCheckpoint"));
        int[] cleanupBaseline = {0};
        int totalWrites = runtime.run(runId).placer.remaining();
        helper.onEachTick(() -> {
            try {
                var run = runtime.run(runId);
                helper.assertTrue(run != null && (cleanup || run.record.phase != cn.saodg.domain.run.RunPhase.RETURNING), "The fixture must exist before deliberate interruption");
                if (cleanup) {
                    if (run.record.phase == cn.saodg.domain.run.RunPhase.EXPLORING && cleanupBaseline[0] == 0) {
                        cleanupBaseline[0] = occupiedBlocks(server, slot, run.record.save().getList("regions", Tag.TAG_COMPOUND));
                        helper.assertTrue(cleanupBaseline[0] > 0, "Cleanup must start from real placed rooms");
                        runtime.abort(runId, "cleanup_interruption_fixture"); return;
                    }
                    if (run.record.phase != cn.saodg.domain.run.RunPhase.CLEANING || run.cleanup == null) { return; }
                    var middle = run.record.regions.get(run.record.regions.size() / 2);
                    var tail = run.record.regions.get(run.record.regions.size() - 1);
                    var dungeon = server.getLevel(InstanceServiceDimension.KEY);
                    if (!dungeon.getBlockState(regionBase(slot, middle.cell().x(), middle.cell().z(), middle.stride())).isAir()) { return; }
                    helper.assertTrue(!dungeon.getBlockState(regionBase(slot, tail.cell().x(), tail.cell().z(), tail.stride())).isAir(),
                            "Interrupt only after the middle floor is erased while the final room still exists");
                }
                if (generation) {
                    helper.assertTrue(run.record.phase == cn.saodg.domain.run.RunPhase.GENERATING && run.placer.remaining() > 0,
                            "Generation interruption must precede completed placement and admission");
                    if (run.placer.remaining() > totalWrites / 2) { return; }
                } else if (!cleanup && run.record.phase != cn.saodg.domain.run.RunPhase.EXPLORING) { return; }
                runtime.checkpoint(); server.saveEverything(false, true, true);
                var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(player.getUUID());
                helper.assertTrue(disk != null && disk.getString("Dimension").equals(generation || cleanup ? original.dimension().location().toString() : "saodg:dungeon")
                                && disk.getInt("playerGameType") == (generation || cleanup ? original.gameMode().getId() : GameType.ADVENTURE.getId()),
                        "The crash must preserve a real player file in the correct pre/post-admission dimension and mode");
                var fixture = new CompoundTag(); fixture.putUUID("player", player.getUUID()); fixture.putUUID("run", runId); fixture.putInt("slot", slot);
                var arena = run.layout.rooms().stream().filter(room -> room.kind() == cn.saodg.domain.layout.Layout.Kind.BOSS).findFirst().orElseThrow();
                var arenaBase = cn.saodg.platform.forge.StructurePlacer.origin(slot, arena);
                helper.assertTrue(arena.origin().equals(cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN)
                                && (generation || !server.getLevel(InstanceServiceDimension.KEY).getBlockState(arenaBase).isAir()), "The abrupt exit must retain its detached-arena reservation");
                if (generation) {
                    var placedBase = cn.saodg.platform.forge.StructurePlacer.origin(slot, run.layout.rooms().get(0));
                    helper.assertTrue(!server.getLevel(InstanceServiceDimension.KEY).getBlockState(placedBase).isAir()
                                    && player.level() == helper.getLevel() && runtime.pendingReturns() == 1
                                    && runtime.slots().get(slot).state() == cn.saodg.domain.instance.SlotAllocator.State.RESERVED,
                            "Partly written rooms must be real while the player remains outside with a durable RESERVED slot and return marker");
                    fixture.putBoolean("generation", true); fixture.putInt("total_writes", totalWrites); fixture.putInt("remaining_writes", run.placer.remaining());
                    fixture.put("regions", run.record.save().getList("regions", Tag.TAG_COMPOUND).copy());
                    var journal = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/state.nbt")).load();
                    helper.assertTrue(journal != null && journal.getList("runs", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
                                    .anyMatch(value -> value.getUUID("id").equals(runId) && value.getString("phase").equals("GENERATING")
                                            && value.getList("regions", Tag.TAG_COMPOUND).equals(fixture.getList("regions", Tag.TAG_COMPOUND))),
                            "The actual world journal must confirm GENERATING and the full physical cleanup manifest before abrupt exit");
                    System.out.println("SAODG_GENERATION_PARTIAL total=" + totalWrites + " remaining=" + run.placer.remaining());
                }
                if (cleanup) {
                    var regions = run.record.save().getList("regions", Tag.TAG_COMPOUND).copy();
                    int remaining = occupiedBlocks(server, slot, regions);
                    helper.assertTrue(remaining > 0 && remaining < cleanupBaseline[0] && player.level() == helper.getLevel()
                                    && runtime.pendingReturns() == 0 && run.cleanup.ticketCount() > 0
                                    && runtime.slots().get(slot).state() == cn.saodg.domain.instance.SlotAllocator.State.CLEANING,
                            "Partial cleanup must preserve real residual blocks and its CLEANING lease after the actual member return");
                    fixture.putBoolean("cleanup", true); fixture.putInt("initial_blocks", cleanupBaseline[0]); fixture.putInt("remaining_blocks", remaining);
                    fixture.put("regions", regions); fixture.put("review", review(runtime, player.getUUID(), runId).copy());
                    var journal = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/state.nbt")).load();
                    helper.assertTrue(journal != null && journal.getList("runs", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
                                    .anyMatch(value -> value.getUUID("id").equals(runId) && value.getString("phase").equals("CLEANING")
                                            && value.getList("regions", Tag.TAG_COMPOUND).equals(regions)),
                            "The durable world journal must retain CLEANING and its exact cleanup manifest");
                    System.out.println("SAODG_CLEANUP_PARTIAL initial=" + cleanupBaseline[0] + " remaining=" + remaining);
                }
                fixture.putInt("arena_x", arenaBase.getX()); fixture.putInt("arena_y", arenaBase.getY()); fixture.putInt("arena_z", arenaBase.getZ());
                fixture.putInt("arena_height", run.snapshot.rooms().get(arena.definitionId()).height());
                fixture.put("home", original.save()); marker.save(fixture);
                Files.writeString(directory.resolve("recovery-prepared.json"), "{\"run\":\"" + runId + "\",\"player\":\"" + player.getUUID() + "\"}");
                System.out.println("SAODG_RECOVERY_CRASH_READY " + runId); System.out.flush();
                Runtime.getRuntime().halt(73); // Explicit experiment only: skip all shutdown/stop/return callbacks.
            } catch (Exception error) { throw new GameTestAssertException("Recovery preparation failed: " + error); }
        });
    }

    private static void verifyRecovery(GameTestHelper helper, AtomicNbtStore marker, Path directory) throws Exception {
        var fixture = marker.load(); if (fixture == null) { throw new IllegalStateException("Crash fixture is missing; do not fabricate a baseline"); }
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        UUID playerId = fixture.getUUID("player"), runId = fixture.getUUID("run"); int slot = fixture.getInt("slot");
        ReturnLocation home = ReturnLocation.load(fixture.getCompound("home"));
        var initial = review(runtime, playerId, runId);
        boolean settlement = fixture.getBoolean("settlement");
        if (settlement) {
            helper.assertTrue(initial.getString("outcome").equals("COMPLETED") && initial.contains("score"), "Restart during settlement must retain success instead of inventing a failure");
            for (Tag value : fixture.getList("offers", Tag.TAG_COMPOUND)) {
                var saved = (CompoundTag) value; var current = runtime.rewards().operation(saved.getUUID("id"));
                helper.assertTrue(current != null && cn.saodg.infrastructure.persistence.RewardCodec.operation(current).equals(saved), "Offer UUID, choices, payload and revision must survive process restart exactly");
            }
        } else {
        if (fixture.getBoolean("cleanup")) {
            helper.assertTrue(initial.equals(fixture.getCompound("review")), "Restart during cleanup must preserve the already archived abort exactly");
        } else {
            helper.assertTrue(initial.getString("outcome").equals("ABORTED") && initial.getString("reason_key").equals("saodg.review.reason.restart")
                            && !initial.getCompound("progress").getBoolean("known") && !initial.contains("score") && !initial.getBoolean("clear_certified"),
                    "Startup must persist one restart abort with unknown room statistics, no score or clear certificate");
        }
        helper.assertTrue(runtime.rewards().offers(playerId).isEmpty()
                        && runtime.rewards().facts().stream().noneMatch(value -> value.runId().equals(runId)), "Interrupted encounters cannot create success assets/facts");
        }
        var actor = login(server, playerId); var player = actor.player();
        cn.saodg.platform.forge.CleanupJob[] observedCleanup = {null};
        helper.onEachTick(() -> {
            try {
                var recovering = runtime.run(runId);
                if (recovering != null && recovering.cleanup != null) { observedCleanup[0] = recovering.cleanup; }
                if (runtime.run(runId) != null || runtime.pendingReturns() != 0) { return; }
                helper.assertTrue(player.level().dimension().equals(home.dimension()) && player.position().distanceToSqr(home.x(), home.y(), home.z()) < .01
                                && player.gameMode.getGameModeForPlayer() == home.gameMode(), "Actual re-login must restore saved location and game mode");
                helper.assertTrue(player.getInventory().getItem(0).is(Items.DIAMOND) && player.getInventory().getItem(0).getCount() == 3
                                && player.getInventory().items.stream().skip(1).allMatch(ItemStack::isEmpty)
                                && player.getInventory().armor.stream().allMatch(ItemStack::isEmpty) && player.getInventory().offhand.stream().allMatch(ItemStack::isEmpty),
                        "Recovery must retain the original three diamonds without a duplicate reward");
                helper.assertTrue(player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).getLong("sao_kol_balance") == 456789L,
                        "The existing owner wallet field is preserved");
                helper.assertTrue(runtime.slots().get(slot).state() == cn.saodg.domain.instance.SlotAllocator.State.FREE
                                && runtime.runs().stream().allMatch(value -> (value.placer == null || value.placer.ticketCount() == 0)
                                && (value.cleanup == null || value.cleanup.ticketCount() == 0)),
                        "Only verified cleanup releases the crashed run's slot and tickets");
                if (fixture.getBoolean("generation") || fixture.getBoolean("cleanup")) {
                    helper.assertTrue(observedCleanup[0] != null && observedCleanup[0].ticketCount() == 0,
                            "The actual recovered cleanup job must release its tickets before its runtime index is removed");
                    helper.assertTrue(fixture.getBoolean("cleanup")
                                    ? fixture.getInt("remaining_blocks") > 0 && fixture.getInt("remaining_blocks") < fixture.getInt("initial_blocks")
                                    : fixture.getInt("remaining_writes") > 0 && fixture.getInt("remaining_writes") <= fixture.getInt("total_writes") / 2,
                            "Recovery must use saved evidence of actual partial placement or cleanup");
                    var dungeon = server.getLevel(InstanceServiceDimension.KEY);
                    for (Tag value : fixture.getList("regions", Tag.TAG_COMPOUND)) {
                        var region = (CompoundTag) value; int stride = cn.saodg.infrastructure.persistence.RunRecord.regionStride(region);
                        var base = new BlockPos(slot * 1024 + region.getInt("x") * stride, 64, region.getInt("z") * stride);
                        for (var at : BlockPos.betweenClosed(base, base.offset(stride - 1, region.getInt("height") - 1, stride - 1))) {
                            helper.assertTrue(dungeon.getBlockState(at).isAir(), "Restart must erase every reserved partial-room/connector block using its persisted stride");
                        }
                    }
                }
                if (fixture.contains("arena_height")) {
                    var arenaBase = new BlockPos(fixture.getInt("arena_x"), fixture.getInt("arena_y"), fixture.getInt("arena_z"));
                    var dungeon = server.getLevel(InstanceServiceDimension.KEY);
                    for (var at : BlockPos.betweenClosed(arenaBase, arenaBase.offset(47, fixture.getInt("arena_height") - 1, 47))) {
                        helper.assertTrue(dungeon.getBlockState(at).isAir(), "Process restart must clean the saved detached arena even though no layout snapshot is regenerated");
                    }
                }
                runtime.loggedIn(player); runtime.checkpoint();
                helper.assertTrue(review(runtime, playerId, runId).equals(initial), "Repeated login/checkpoint cannot rewrite or duplicate the review");
                var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(playerId);
                helper.assertTrue(disk.getString("Dimension").equals(home.dimension().location().toString()) && disk.getInt("playerGameType") == home.gameMode().getId(),
                        "The returned position/mode must also have a real player-file receipt");
                var inventory = disk.getList("Inventory", Tag.TAG_COMPOUND);
                helper.assertTrue(inventory.size() == 1 && inventory.getCompound(0).getByte("Slot") == 0
                                && ItemStack.of(inventory.getCompound(0)).is(Items.DIAMOND) && ItemStack.of(inventory.getCompound(0)).getCount() == 3,
                        "The read-back player file must preserve exactly the original inventory too");
                if (settlement) {
                    helper.assertTrue(runtime.rewards().offers(playerId).stream().filter(value -> value.runId().equals(runId)).count() == 2, "Cleanup cannot create or remove personal reward plans");
                    for (Tag value : fixture.getList("offers", Tag.TAG_COMPOUND)) {
                        var original = (CompoundTag) value; var operation = runtime.rewards().operation(original.getUUID("id")); var choice = operation.choices().keySet().stream().sorted().findFirst().orElseThrow();
                        var result = runtime.rewards().claim(player, operation.id(), choice, operation.revision());
                        helper.assertTrue(result.status() == cn.saodg.application.RewardService.Status.APPLIED, "Both restored personal offers must actually be claimable outside after restart");
                        var inventoryAfter = player.getInventory().save(new net.minecraft.nbt.ListTag()).copy(); var after = runtime.rewards().operation(operation.id());
                        var repeated = runtime.rewards().claim(player, after.id(), choice, after.revision());
                        helper.assertTrue(repeated.status() == cn.saodg.application.RewardService.Status.ALREADY_APPLIED && inventoryAfter.equals(player.getInventory().save(new net.minecraft.nbt.ListTag())), "Repeated restored claim must not grant more items");
                    }
                    helper.assertTrue(player.getInventory().getItem(0).is(Items.DIAMOND) && player.getInventory().getItem(0).getCount() == 3, "Explicit reward claims cannot consume the original diamonds");
                }
                server.getPlayerList().remove(player); actor.channel().finishAndReleaseAll();
                Files.writeString(directory.resolve("recovery-passed.json"), "{\"passed\":true,\"run\":\"" + runId + "\",\"player\":\"" + playerId + "\"}"); helper.succeed();
            } catch (Exception error) { throw new GameTestAssertException("Process recovery verification failed: " + error); }
        });
    }

    private static CompoundTag review(InstanceService runtime, UUID player, UUID run) {
        var matches = runtime.resultSummaries(player, 100).stream().map(value -> (CompoundTag) value).filter(value -> value.getUUID("id").equals(run)).toList();
        if (matches.size() != 1) { throw new IllegalStateException("Expected exactly one durable recovery review"); } return matches.get(0);
    }
    private static BlockPos regionBase(int slot, int x, int z, int stride) {
        return new BlockPos(slot * 1024 + x * stride, 64, z * stride);
    }
    private static int occupiedBlocks(MinecraftServer server, int slot, net.minecraft.nbt.ListTag regions) {
        int occupied = 0; var dungeon = server.getLevel(InstanceServiceDimension.KEY);
        for (Tag value : regions) {
            var region = (CompoundTag) value; int stride = cn.saodg.infrastructure.persistence.RunRecord.regionStride(region);
            var base = regionBase(slot, region.getInt("x"), region.getInt("z"), stride);
            for (var at : BlockPos.betweenClosed(base, base.offset(stride - 1, region.getInt("height") - 1, stride - 1))) {
                if (!dungeon.getBlockState(at).isAir()) { occupied++; }
            }
        }
        return occupied;
    }
    private ProcessRecoveryGameTest() {}
}
