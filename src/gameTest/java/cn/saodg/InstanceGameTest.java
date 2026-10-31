package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.DungeonWorldData;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.StructurePlacer;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InstanceGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void failedContentReloadRetainsPreviousSnapshot(GameTestHelper helper) {
        var candidate = new cn.saodg.infrastructure.content.ContentCatalog();
        var barrier = new net.minecraft.server.packs.resources.PreparableReloadListener.PreparationBarrier() {
            @Override public <T> java.util.concurrent.CompletableFuture<T> wait(T prepared) {
                return java.util.concurrent.CompletableFuture.completedFuture(prepared);
            }
        };
        var profiler = net.minecraft.util.profiling.InactiveProfiler.INSTANCE;
        candidate.reload(barrier, helper.getLevel().getServer().getResourceManager(), profiler, profiler, Runnable::run, Runnable::run).join();
        var valid = candidate.snapshot();
        var expectedRooms = Saodg.CONTENT.snapshot().dungeons().values().stream().flatMap(dungeon -> dungeon.roomPool().stream()).collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(valid.rooms().keySet().equals(expectedRooms) && valid.rooms().values().stream().allMatch(InstanceGameTest::hasAllDeclaredParts),
                "Every active room and all declared runtime parts must load before fault injection");
        candidate.reload(barrier, net.minecraft.server.packs.resources.ResourceManager.Empty.INSTANCE,
                profiler, profiler, Runnable::run, Runnable::run).join();
        helper.assertTrue(valid == candidate.snapshot(), "Rejected reload must retain the entire prior snapshot");
        helper.assertTrue(!candidate.lastError().isEmpty(), "Rejected reload must report a diagnostic");
        helper.assertTrue(valid.hash().equals(Saodg.CONTENT.snapshot().hash()), "Failed candidate must not change live content");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 3000)
    public static void actualLobbyEntryReturnAndSlotRecycle(GameTestHelper helper) throws Exception {
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(InstanceService.require(helper.getLevel().getServer()).runs().stream()
                        .allMatch(r -> InstanceService.require(helper.getLevel().getServer()).slots().get(r.record.slot).state() == cn.saodg.domain.instance.SlotAllocator.State.QUARANTINED),
                "Waiting for retained recovery/cleanup jobs from a previous test process"))
                .thenExecute(() -> {
                    try { actualCycle(helper, false); }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Instance fixture setup failed: " + error); }
                });
    }

    @GameTest(template = "empty", templateNamespace = "saodg_foreign", batch = "review_foreign", timeoutTicks = 3000)
    public static void foreignAssetQuarantineArchivesAbortWithoutChangingContainer(GameTestHelper helper) {
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(InstanceService.require(helper.getLevel().getServer()).runs().stream()
                        .allMatch(r -> InstanceService.require(helper.getLevel().getServer()).slots().get(r.record.slot).state() == cn.saodg.domain.instance.SlotAllocator.State.QUARANTINED),
                "Waiting for active instance jobs"))
                .thenExecute(() -> {
                    try { actualCycle(helper, true); }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Foreign asset fixture setup failed: " + error); }
                });
    }

    private static void actualCycle(GameTestHelper helper, boolean obstruction) throws Exception {
        var server = helper.getLevel().getServer();
        var runtime = InstanceService.require(server);
        int originalPendingReturns = runtime.pendingReturns();
        boolean enabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get();
        var rules = helper.getLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
        boolean previousKeep = rules.get();
        int previousGenerationTimeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        // GameTest advances ticks faster than asynchronous disk/chunk loading.
        SaodgConfig.GENERATION_TIMEOUT_TICKS.set(1800);
        // Vanilla's helper supplies a Connection without a Netty channel; Forge login hooks require one.
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel();
        channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection));
        connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("embedded", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new net.minecraft.server.level.ServerPlayer(server, helper.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "saodg_fixture"));
        server.getPlayerList().placeNewPlayer(connection, player);
        rules.set(true, server); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true);
        // Batch structures are replaced between tests. Keep the captured home outside that area,
        // so a valid safety fallback cannot turn this original-position assertion into a flaky failure.
        BlockPos origin = new BlockPos(obstruction ? 16000 : 16008, 70, 16000);
        for (var at : BlockPos.betweenClosed(origin.offset(-2, -1, -2), origin.offset(2, 2, 2))) {
            helper.getLevel().setBlock(at, at.getY() < origin.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
        }
        player.teleportTo(helper.getLevel(), origin.getX() + .5, origin.getY(), origin.getZ() + .5, 27, 13);
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO); player.fallDistance = 0;
        player.setGameMode(GameType.CREATIVE);
        helper.assertTrue(ReturnLocation.safe(helper.getLevel(), player.getX(), player.getY(), player.getZ()), "Fixture return point must be safe before admission: " + origin);
        var lobby = runtime.createLobby(player, "trial");
        var previousDifficulty = server.getWorldData().getDifficulty();
        try {
            server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
            boolean rejected = false;
            try { runtime.startLobby(player, lobby.revision(), 88413); }
            catch (IllegalStateException expected) { rejected = expected.getMessage().equals("saodg.error.peaceful"); }
            helper.assertTrue(rejected && runtime.runForPlayer(player.getUUID()) == null && runtime.pendingReturns() == originalPendingReturns,
                    "Peaceful must be rejected before reserving a slot or changing player state");
        } finally { server.setDifficulty(previousDifficulty, true); }
        helper.assertTrue(server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(0), "saodg ready") == 1,
                "A member can ready the current lobby without copying an internal revision");
        helper.assertTrue(server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(0), "saodg start") == 1
                        && runtime.runForPlayer(player.getUUID()) != null,
                "The ready leader can start without operator permission or an explicit revision");
        UUID id = runtime.runForPlayer(player.getUUID()).record.id;
        int ownSlot = runtime.run(id).record.slot;
        var dungeon = server.getLevel(InstanceServiceDimension.KEY);
        var firstRoom = runtime.run(id).layout.rooms().get(0);
        var firstDefinition = runtime.run(id).snapshot.rooms().get(firstRoom.definitionId());
        BlockPos foreign = StructurePlacer.world(ownSlot, firstRoom, firstDefinition, firstDefinition.arrival());
        if (obstruction) {
            dungeon.setBlock(foreign, Blocks.CHEST.defaultBlockState(), 2 | 16);
            ((net.minecraft.world.level.block.entity.ChestBlockEntity) dungeon.getBlockEntity(foreign))
                    .setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 3));
        }
        helper.assertTrue(runtime.pendingReturns() == originalPendingReturns + 1, "Return journal must precede block generation and teleport");
        boolean[] entered = {false};
        helper.onEachTick(() -> {
            try {
                if (obstruction && !entered[0]) {
                    var run = runtime.run(id);
                    helper.assertTrue(run != null && !run.record.phase.isCombatTimed(), "Foreign assets must stop placement before admission");
                    if (runtime.slots().get(ownSlot).state() != cn.saodg.domain.instance.SlotAllocator.State.QUARANTINED
                            || runtime.pendingReturns() != originalPendingReturns) { return; }
                    helper.assertTrue(run.record.reason.equals("preflight_foreign_content") && player.level() == helper.getLevel()
                                    && player.blockPosition().equals(origin) && player.gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                            "Quarantine must retain its reason and safely restore the actual player: reason=" + run.record.reason
                                    + ", actual=" + player.level().dimension().location() + "/" + player.position() + "/" + player.gameMode.getGameModeForPlayer()
                                    + ", expected=" + origin + ", safe=" + ReturnLocation.safe(helper.getLevel(), origin.getX() + .5, origin.getY(), origin.getZ() + .5));
                    var chest = dungeon.getBlockEntity(foreign);
                    helper.assertTrue(dungeon.getBlockState(foreign).is(Blocks.CHEST)
                                    && chest instanceof net.minecraft.world.level.block.entity.ChestBlockEntity container
                                    && container.getItem(0).is(net.minecraft.world.item.Items.DIAMOND) && container.getItem(0).getCount() == 3,
                            "Preflight must preserve the foreign chest and its complete contents");
                    var reviews = runtime.resultSummaries(player.getUUID(), 100).stream().map(value -> (CompoundTag) value)
                            .filter(value -> value.getUUID("id").equals(id)).toList();
                    helper.assertTrue(reviews.size() == 1 && reviews.get(0).getString("outcome").equals("ABORTED")
                                    && !reviews.get(0).contains("score") && !reviews.get(0).getBoolean("clear_certified"),
                            "Quarantine before entry still needs one system-abort review without success state");
                    // Only this test's known container is removed, after preservation has been proved.
                    dungeon.removeBlockEntity(foreign); dungeon.setBlock(foreign, Blocks.AIR.defaultBlockState(), 2 | 16);
                    runtime.retryCleanup(player.getUUID(), id, "fixture_removed_own_chest"); entered[0] = true; return;
                }
                if (!entered[0]) {
                    var run = runtime.runs().stream().filter(r -> r.record.id.equals(id)).findFirst().orElseThrow();
                    helper.assertTrue(run.record.phase != cn.saodg.domain.run.RunPhase.RETURNING
                                    && run.record.phase != cn.saodg.domain.run.RunPhase.CLEANING,
                            "Entry aborted before EXPLORING: " + run.record.reason);
                    if (run.record.phase == cn.saodg.domain.run.RunPhase.EXPLORING) {
                        helper.assertTrue(player.level().dimension().equals(InstanceServiceDimension.KEY), "Entry must change dimension");
                        helper.assertTrue(player.gameMode.getGameModeForPlayer() == GameType.ADVENTURE, "Temporary game mode must be adventure");
                        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(player.getYRot() - 180)) < .01,
                                "Entry must face the actual north main door, rather than the sealed south wall");
                        int selected = player.getInventory().selected;
                        player.getInventory().items.set(selected, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PAPER));
                        helper.assertTrue(!player.drop(false) && player.getInventory().items.get(selected).getCount() == 1,
                                "Dungeon drop guard must reject before removing the inventory item");
                        player.inventoryMenu.clicked(36 + selected, 0, net.minecraft.world.inventory.ClickType.THROW, player);
                        helper.assertTrue(player.getInventory().items.get(selected).getCount() == 1, "Inventory THROW must not bypass dungeon drop policy");
                        player.getInventory().items.set(selected, net.minecraft.world.item.ItemStack.EMPTY);
                        entered[0] = true; runtime.leave(player);
                        helper.assertTrue(player.level() == helper.getLevel(), "Leave must return to the origin dimension");
                        helper.assertTrue(player.gameMode.getGameModeForPlayer() == GameType.CREATIVE, "Original game mode must be restored");
                        helper.assertTrue(player.blockPosition().equals(origin), "Valid original position must be restored");
                        helper.assertTrue(runtime.pendingReturns() == originalPendingReturns, "Return journal may clear only after verified player-file save");
                        var reviews = runtime.resultSummaries(player.getUUID(), 100).stream().map(value -> (CompoundTag) value)
                                .filter(value -> value.getUUID("id").equals(id)).toList();
                        helper.assertTrue(reviews.size() == 1 && reviews.get(0).getString("outcome").equals("WITHDRAWN")
                                        && !reviews.get(0).contains("score") && !reviews.get(0).getBoolean("clear_certified"),
                                "Voluntary final departure must preserve one non-success review without a score or certificate");
                        helper.assertTrue(runtime.resultSummaries(UUID.randomUUID(), 100).stream().map(value -> (CompoundTag) value)
                                        .noneMatch(value -> value.getUUID("id").equals(id)),
                                "An unrelated player cannot read this run's review");
                    }
                } else if (runtime.runs().stream().noneMatch(r -> r.record.id.equals(id))) {
                    helper.assertTrue(runtime.slots().get(ownSlot).state() == cn.saodg.domain.instance.SlotAllocator.State.FREE,
                            "Verified cleanup must release this run's slot without modifying other retained/quarantined slots");
                    server.getPlayerList().remove(player);
                    channel.finishAndReleaseAll();
                    rules.set(previousKeep, server); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(enabled);
                    SaodgConfig.GENERATION_TIMEOUT_TICKS.set(previousGenerationTimeout);
                    helper.succeed();
                }
            } catch (Exception error) {
                rules.set(previousKeep, server); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(enabled);
                SaodgConfig.GENERATION_TIMEOUT_TICKS.set(previousGenerationTimeout);
                throw new net.minecraft.gametest.framework.GameTestAssertException("Actual instance cycle failed: " + error);
            }
        });
    }

    @GameTest(template = "empty")
    public static void contentAndFixedDimensionLoad(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        helper.assertTrue(server.getLevel(InstanceServiceDimension.KEY) != null, "Fixed dungeon dimension must be registered");
        var snapshot = Saodg.CONTENT.snapshot();
        var expected = snapshot.dungeons().values().stream().flatMap(dungeon -> dungeon.roomPool().stream()).collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(snapshot.rooms().keySet().equals(expected), "Every room referenced by every active dungeon must load");
        helper.assertTrue(snapshot.rooms().values().stream().allMatch(InstanceGameTest::hasAllDeclaredParts),
                "Every declared full or layered part must reach the runtime snapshot");
        helper.assertTrue(Saodg.CONTENT.lastError().isEmpty(), "Initial content must pass candidate validation");
        var runtime = InstanceService.find(server);
        helper.assertTrue(runtime != null && runtime.healthy(), "Verified journal must be available");
        helper.succeed();
    }

    private static boolean hasAllDeclaredParts(cn.saodg.infrastructure.content.DungeonContent.Room room) {
        var source = com.google.gson.JsonParser.parseString(room.json()).getAsJsonObject();
        int expected = source.has("parts") ? source.getAsJsonArray("parts").size() : 1;
        return !room.parts().isEmpty() && room.parts().size() == expected;
    }

    @GameTest(template = "empty")
    public static void criticalJournalReadBackAndUnknownSchemaPreservation(GameTestHelper helper) throws Exception {
        var file = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("data/saodg_gametest_barrier.nbt");
        var store = new AtomicNbtStore(file);
        CompoundTag state = new CompoundTag(); state.putInt("schema_version", 1); state.putLong("revision", 1);
        for (String key : new String[] {"runs", "returns", "rewards", "slots", "outbox"}) { state.put(key, new ListTag()); }
        store.save(state); DungeonWorldData.validate(store.load());
        helper.assertTrue(state.equals(store.load()), "Critical journal must round-trip through disk");
        state.putInt("schema_version", 999); store.save(state);
        boolean rejected = false;
        try { DungeonWorldData.validate(store.load()); } catch (java.io.IOException expected) { rejected = true; }
        helper.assertTrue(rejected, "Unknown schema must be rejected");
        helper.assertTrue(store.load().getInt("schema_version") == 999, "Unknown schema must not be overwritten");
        Files.delete(file);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reservationAndCleanupManifestRoundTrip(GameTestHelper helper) throws Exception {
        var snapshot = Saodg.CONTENT.snapshot(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        Layout layout = new LayoutGenerator().generate(731L, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        UUID player = UUID.randomUUID();
        RunRecord run = new RunRecord(UUID.randomUUID(), 1, List.of(player), layout, snapshot, definition, "trial");
        run.discovered.add(0); run.eliminated.add(player); run.present.put(player, 456L); run.actions.put(player, 2);
        CompoundTag saved = run.save(); RunRecord restored = RunRecord.load(saved);
        helper.assertTrue(saved.equals(restored.save()), "Run snapshot and cleanup manifest must round-trip exactly");
        var occupied = layout.rooms().stream().flatMap(room -> room.occupied().stream()).collect(java.util.stream.Collectors.toSet());
        helper.assertTrue(restored.regions.size() == occupied.size()
                        && restored.regions.stream().map(RunRecord.Region::cell).collect(java.util.stream.Collectors.toSet()).equals(occupied),
                "Cleanup must cover every occupied cell, including sparse-room arms, without writing into holes");
        helper.assertTrue(restored.eliminated.contains(player), "Eliminated players must not regain survival membership");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void fiftyPlacementCyclesReleaseTicketsAndStayIsolated(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        BlockPos first = new BlockPos(10000, 70, 0), second = new BlockPos(11024, 70, 0);
        int[] cycle = {0}; StructurePlacer[] current = new StructurePlacer[2];
        helper.onEachTick(() -> {
            if (current[0] == null) {
                current[0] = new StructurePlacer(level, UUID.randomUUID(), List.of(new StructurePlacer.Write(first, Blocks.STONE_BRICKS.defaultBlockState())));
                current[1] = new StructurePlacer(level, UUID.randomUUID(), List.of(new StructurePlacer.Write(second, Blocks.DEEPSLATE_TILES.defaultBlockState())));
            }
            boolean a = current[0].tick(1), b = current[1].tick(1);
            if (a && b) {
                helper.assertTrue(level.getBlockState(first).is(Blocks.STONE_BRICKS), "First owner must retain its blocks");
                helper.assertTrue(level.getBlockState(second).is(Blocks.DEEPSLATE_TILES), "Second owner must retain its blocks");
                helper.assertTrue(current[0].ticketCount() == 1 && current[1].ticketCount() == 1, "Each job must own its ticket");
                current[0].close(); current[1].close();
                helper.assertTrue(current[0].ticketCount() == 0 && current[1].ticketCount() == 0, "Every cycle must release tickets");
                level.setBlock(first, Blocks.AIR.defaultBlockState(), 2 | 16); level.setBlock(second, Blocks.AIR.defaultBlockState(), 2 | 16);
                current[0] = null; current[1] = null;
                if (++cycle[0] == 50) { helper.succeed(); }
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void placementPreflightPreservesForeignAssets(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        BlockPos pos = new BlockPos(12048, 70, 0); level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 2 | 16);
        var job = new StructurePlacer(level, UUID.randomUUID(), List.of(new StructurePlacer.Write(pos, Blocks.AIR.defaultBlockState())));
        helper.onEachTick(() -> {
            try {
                if (job.tick(1)) { job.close(); helper.fail("Placement must reject the foreign chest before any write"); }
            }
            catch (StructurePlacer.ForeignContentException expected) {
                job.close();
                helper.assertTrue(level.getBlockState(pos).is(Blocks.CHEST), "Foreign container must survive a failed preflight");
                helper.assertTrue(job.ticketCount() == 0, "Failed preflight must release tickets");
                level.removeBlockEntity(pos); level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
                helper.succeed();
            }
        });
    }

    @GameTest(template = "empty")
    public static void returnLocationRejectsObstructionsAndMissingDimensions(GameTestHelper helper) throws Exception {
        BlockPos safe = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlock(safe.below(), Blocks.STONE.defaultBlockState(), 2);
        helper.getLevel().setBlock(safe, Blocks.AIR.defaultBlockState(), 2);
        helper.getLevel().setBlock(safe.above(), Blocks.AIR.defaultBlockState(), 2);
        ReturnLocation original = new ReturnLocation(helper.getLevel().dimension(), safe.getX() + .5, safe.getY(), safe.getZ() + .5, 15, 20, GameType.CREATIVE);
        helper.assertTrue(original.equals(ReturnLocation.load(original.save())), "Return yaw, pitch and game mode must round-trip");
        helper.assertTrue(ReturnLocation.safe(helper.getLevel(), original.x(), original.y(), original.z()), "Verified empty landing must be safe");
        helper.getLevel().setBlock(safe, Blocks.LAVA.defaultBlockState(), 2);
        helper.assertTrue(!ReturnLocation.safe(helper.getLevel(), original.x(), original.y(), original.z()), "Lava must invalidate a return point");
        var missing = new ReturnLocation(ResourceKey.create(Registries.DIMENSION, new ResourceLocation("saodg:missing_test_dimension")),
                0, 70, 0, 15, 20, GameType.CREATIVE);
        var overworld = helper.getLevel().getServer().overworld();
        var previousSpawn = overworld.getSharedSpawnPos(); float previousAngle = overworld.getSharedSpawnAngle();
        BlockPos landing = helper.absolutePos(new BlockPos(2, 1, 1));
        helper.getLevel().setBlock(landing.below(), Blocks.STONE.defaultBlockState(), 2);
        helper.getLevel().setBlock(landing, Blocks.AIR.defaultBlockState(), 2);
        helper.getLevel().setBlock(landing.above(), Blocks.AIR.defaultBlockState(), 2);
        ReturnLocation fallback;
        try {
            overworld.setDefaultSpawnPos(landing, previousAngle);
            fallback = missing.safeDestination(helper.getLevel().getServer());
        } finally { overworld.setDefaultSpawnPos(previousSpawn, previousAngle); }
        helper.assertTrue(fallback.dimension().equals(net.minecraft.world.level.Level.OVERWORLD), "Missing dimension must fall back safely");
        helper.assertTrue(fallback.gameMode() == GameType.CREATIVE, "Fallback must preserve original game mode");
        helper.assertTrue(ReturnLocation.safe(overworld, fallback.x(), fallback.y(), fallback.z()), "Fallback must actually be collision/fluid safe");
        helper.getLevel().setBlock(safe, Blocks.AIR.defaultBlockState(), 2); helper.succeed();
    }
}
