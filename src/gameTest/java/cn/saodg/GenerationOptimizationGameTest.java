package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.*;
import java.util.*;

@GameTestHolder("saodg_generation_opt")
@PrefixGameTestTemplate(false)
public final class GenerationOptimizationGameTest {
    @GameTest(template = "empty", timeoutTicks = 300)
    public static void compactPlanStillInspectsFinalAirAndPreservesLastWriteWins(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var air = new BlockPos(21 * 1024, 80, 0); var stone = air.east(); var foreign = stone.east();
        var writes = List.of(new StructurePlacer.Write(air, Blocks.STONE.defaultBlockState()), new StructurePlacer.Write(air, Blocks.AIR.defaultBlockState()),
                new StructurePlacer.Write(stone, Blocks.STONE.defaultBlockState()), new StructurePlacer.Write(stone, Blocks.STONE.defaultBlockState()),
                new StructurePlacer.Write(foreign, Blocks.AIR.defaultBlockState()));
        level.getChunkAt(air); level.setBlock(foreign, Blocks.STONE_BRICKS.defaultBlockState(), 2);
        var first = new StructurePlacer(level, UUID.randomUUID(), writes);
        helper.assertTrue(first.inspectionCount() == 3 && first.remaining() == 1, "Deduplication must preserve air inspection and only one final solid write");
        StructurePlacer[] active = {first}; boolean[] rejected = {false};
        helper.onEachTick(() -> {
            try {
                boolean done = active[0].tick(2048);
                if (!rejected[0]) { helper.assertTrue(!done, "Foreign final-air coordinate must stop before placement"); return; }
                if (!done) { return; }
                helper.assertTrue(level.getBlockState(air).isAir() && level.getBlockState(stone).is(Blocks.STONE) && level.getBlockState(foreign).isAir(), "Final states must match last-write-wins without intermediate blocks");
                active[0].close(); level.setBlock(stone, Blocks.AIR.defaultBlockState(), 2); helper.succeed();
            } catch (StructurePlacer.ForeignContentException expected) {
                helper.assertTrue(!rejected[0] && level.getBlockState(stone).isAir() && level.getBlockState(foreign).is(Blocks.STONE_BRICKS), "Complete preflight must precede every world write");
                first.close(); level.setBlock(foreign, Blocks.AIR.defaultBlockState(), 2); rejected[0] = true;
                active[0] = new StructurePlacer(level, UUID.randomUUID(), writes);
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void queuedGenerationGetsWorkAndDoesNotTimeoutBehindCleanup(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var field = InstanceService.class.getDeclaredField("allocator"); field.setAccessible(true); var allocator = (SlotAllocator) field.get(runtime);
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true);
        @SuppressWarnings("unchecked") var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(runtime);
        var definition = runtime.content().dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(4567, runtime.content().hash(), definition.sequences().get("trial"), runtime.content().pool(definition));
        var cleaner = fixture(runtime, allocator, layout, RunPhase.CLEANING); runs.put(cleaner.record.id, cleaner);
        allocator.transition(cleaner.record.slot, cleaner.record.id, SlotAllocator.State.CLEANING);
        var generator = fixture(runtime, allocator, layout, RunPhase.GENERATING); runs.put(generator.record.id, generator);
        var region = generator.record.regions.get(0); var writes = new ArrayList<StructurePlacer.Write>();
        for (int i = 0; i < 18000; i++) {
            writes.add(new StructurePlacer.Write(new BlockPos(generator.record.slot * 1024 + region.cell().x() * 49 + i % 49,
                    64 + i / (49 * 49), region.cell().z() * 49 + i / 49 % 49), Blocks.STONE.defaultBlockState()));
        }
        var level = server.getLevel(InstanceServiceDimension.KEY);
        generator.placer = new StructurePlacer(level, generator.record.id, writes); generator.generationStart = -10000;
        runtime.checkpoint(); boolean[] checked = {false};
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(generator.record.phase == RunPhase.GENERATING && generator.generationWorkTicks >= 4,
                    "Old cleanup cannot starve generation or charge queue time as actual work");
            helper.assertTrue(cleaner.cleanup != null || runtime.run(cleaner.record.id) == null, "Cleanup still receives service slices");
            try { runtime.abort(generator.record.id, "generation_scheduling_fixture_complete"); checked[0] = true; }
            catch (Exception error) { throw new RuntimeException(error); }
        });
        helper.onEachTick(() -> {
            if (checked[0] && runtime.run(cleaner.record.id) == null && runtime.run(generator.record.id) == null) { helper.succeed(); }
        });
    }
    private static InstanceService.RuntimeRun fixture(InstanceService runtime, SlotAllocator allocator, Layout layout, RunPhase phase) throws Exception {
        UUID id = UUID.randomUUID(); var lease = allocator.reserve(id, 4); var definition = runtime.content().dungeons().get("saodg:ruins_01");
        var record = new RunRecord(id, lease.slot(), List.of(UUID.randomUUID()), layout, runtime.content(), definition, "trial");
        var tag = record.save(); var regions = new ListTag(); var region = tag.getList("regions", 10).getCompound(0).copy();
        region.putInt("height", 8); region.putInt("base_y", 64); regions.add(region); tag.put("regions", regions);
        record = RunRecord.load(tag); record.phase = phase; return new InstanceService.RuntimeRun(record, null, null);
    }

    @GameTest(template = "empty", timeoutTicks = 4000)
    public static void formerlyTimedOutSeedBuildsWithCompactWrites(GameTestHelper helper) throws Exception {
        var runtime = InstanceService.require(helper.getLevel().getServer()); var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(-1078942544107640552L, "current-pool-benchmark", definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "trial");
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY); var writes = StructurePlacer.prepare(level, 20, layout, snapshot);
        var placer = new StructurePlacer(level, record.id, writes);
        helper.assertTrue(placer.remaining() < writes.size() && placer.inspectionCount() >= placer.remaining(), "Compaction must reduce actual placement without narrowing the inspected area");
        int original = writes.size(), unique = placer.inspectionCount(), solid = placer.remaining(); int[] ticks = {0}; CleanupJob[] cleanup = {null};
        helper.onEachTick(() -> {
            if (cleanup[0] == null) {
                ticks[0]++;
                if (!placer.tick(2048)) { return; }
                cn.saodg.bootstrap.Saodg.LOGGER.info("SAODG generation optimization benchmark: originalWrites={}, inspectedUnique={}, finalSolid={}, serviceTicks={}", original, unique, solid, ticks[0]);
                var stats = placer.stats();
                helper.assertTrue(stats.inspected() + stats.skippedAir() == unique && stats.changedBlocks() == solid
                        && stats.skippedAir() > 0 && stats.peakInFlight() <= 8,
                        "The formerly stalled seed must inspect the entire plan, place every final solid, and respect bounded chunk IO");
                cn.saodg.bootstrap.Saodg.LOGGER.info("SAODG bounded failed-seed regression stages: {}", stats);
                cleanup[0] = new CleanupJob(level, record.id, 20, record.regions, entity -> false);
            }
            if (cleanup[0].tick(8192)) { cleanup[0].close(); placer.close(); helper.succeed(); }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void latestBatchLoadsWithSafeMarkersAndReachableGraphVariants(GameTestHelper helper) {
        var runtime = InstanceService.require(helper.getLevel().getServer()); var snapshot = runtime.content();
        var finalized = snapshot.rooms().values().stream().filter(room -> room.id().startsWith("saodg:finalized/")).toList();
        helper.assertTrue(finalized.size() == 58, "All fifty-eight finalized definitions must actually load");
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        for (var definition : finalized) {
            var room = new Layout.PlacedRoom(0, definition.id(), definition.kind(), new Cell(0, 0), 0, definition.shape(), definition.ports());
            var states = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
            for (var write : StructurePlacer.prepare(level, 0, new Layout(0, "finalized-marker-check", List.of(room), List.of()), snapshot)) { states.put(write.position(), write.state()); }
            var markers = new ArrayList<Point>(definition.spawns()); markers.add(definition.arrival());
            for (var marker : markers) {
                var pos = StructurePlacer.world(0, room, definition, marker);
                for (int y = 0; y < 3; y++) { helper.assertTrue(states.getOrDefault(pos.above(y), Blocks.AIR.defaultBlockState()).isAir(), definition.id() + ": marker headroom"); }
                helper.assertTrue(!states.getOrDefault(pos.below(), Blocks.AIR.defaultBlockState()).getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos.below()).isEmpty(), definition.id() + ": marker support");
            }
        }
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        for (String difficulty : definition.sequences().keySet()) {
            for (long seed = 0; seed < 64; seed++) { new LayoutGenerator().generate(seed, snapshot.hash(), definition.sequences().get(difficulty), snapshot.pool(definition)).validate(6); }
        }
        helper.succeed();
    }
}
