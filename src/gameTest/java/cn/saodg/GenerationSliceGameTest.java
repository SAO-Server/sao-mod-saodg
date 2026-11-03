package cn.saodg;

import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

@GameTestHolder("saodg_generation_slices")
@PrefixGameTestTemplate(false)
public final class GenerationSliceGameTest {
    @GameTest(template = "empty", timeoutTicks = 1000)
    public static void airSectionsSkipQueriesAndPlacementYieldsWithoutLosingWrites(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var origin = new BlockPos(40 * 1024, 64, 0); var writes = new ArrayList<StructurePlacer.Write>();
        for (int x = 0; x < 16; x++) { for (int y = 0; y < 16; y++) { for (int z = 0; z < 16; z++) {
            writes.add(new StructurePlacer.Write(origin.offset(x, y, z), Blocks.STONE.defaultBlockState()));
        } } }
        var clock = new AtomicLong(); var placer = new StructurePlacer(level, UUID.randomUUID(), writes, () -> clock.addAndGet(10_000));
        var finished = new boolean[1];
        helper.onEachTick(() -> {
            if (finished[0]) { return; }
            try {
                if (!placer.tick(8192, 4, .1)) { return; }
                var stats = placer.stats();
                helper.assertTrue(stats.skippedAir() == 4096 && stats.inspected() == 0, "All-air section checks every planned position without per-block queries");
                helper.assertTrue(stats.changedBlocks() == 4096 && stats.yields() > 0 && stats.workTicks() > 2, "Deadline must split actual world writes across ticks and preserve every block");
                helper.assertTrue(stats.peakInFlight() <= 8 && stats.checkingNanos() > 0 && stats.placingNanos() > 0, "Bounded IO and stage timings recorded");
                for (var write : writes) { helper.assertTrue(level.getBlockState(write.position()).equals(write.state()), "Final world equals plan"); }
                cn.saodg.bootstrap.Saodg.LOGGER.info("SAODG deterministic generation slice stats: {}", stats);
                finished[0] = true; helper.succeed();
            } finally {
                if (finished[0]) { placer.close(); writes.forEach(w -> level.setBlock(w.position(), Blocks.AIR.defaultBlockState(), 2)); }
            }
        });
    }
    @GameTest(template = "empty", timeoutTicks = 1000)
    public static void lateForeignBlockAfterYieldIsNotSkippedByStaleAirProof(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var origin = new BlockPos(41 * 1024, 64, 0); var foreign = origin.offset(15, 144, 15); var target = origin.above(145);
        var writes = new ArrayList<StructurePlacer.Write>();
        for (int section = 0; section < 10; section++) { for (int x = 0; x < 16; x++) { for (int z = 0; z < 16; z++) {
            writes.add(new StructurePlacer.Write(origin.offset(x, section * 16, z), Blocks.AIR.defaultBlockState()));
        } } }
        writes.add(new StructurePlacer.Write(target, Blocks.STONE.defaultBlockState()));
        var placer = new StructurePlacer(level, UUID.randomUUID(), writes); var injected = new boolean[1]; var finished = new boolean[1];
        helper.onEachTick(() -> {
            if (finished[0]) { return; }
            try {
                boolean done = placer.tick(1, 4, 20);
                helper.assertTrue(!done, "Foreign content must prevent completion");
                if (!injected[0] && placer.stats().skippedAir() > 0) {
                    level.setBlock(foreign, Blocks.CHEST.defaultBlockState(), 2); injected[0] = true;
                }
            } catch (StructurePlacer.ForeignContentException expected) {
                helper.assertTrue(injected[0] && level.getBlockState(target).isAir() && level.getBlockEntity(foreign) != null,
                        "Revalidate the live section after yielding; do not erase foreign blocks/assets");
                finished[0] = true; placer.close(); level.removeBlock(foreign, false); helper.succeed();
            }
        });
    }
    @GameTest(template = "empty", timeoutTicks = 1000)
    public static void pendingBlockEntityNbtCannotHideInsideAnAirSection(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY); var at = new BlockPos(43 * 1024, 64, 0);
        var chunk = level.getChunkAt(at); var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("id", "minecraft:chest"); tag.putInt("x", at.getX()); tag.putInt("y", at.getY()); tag.putInt("z", at.getZ());
        chunk.setBlockEntityNbt(tag);
        helper.assertTrue(chunk.getBlockState(at).isAir() && chunk.getBlockEntitiesPos().contains(at), "Pending entity data exists without a solid block");
        var placer = new StructurePlacer(level, UUID.randomUUID(), List.of(new StructurePlacer.Write(at, Blocks.STONE.defaultBlockState())));
        var done = new boolean[1];
        helper.onEachTick(() -> {
            if (done[0]) { return; }
            try {
                // Native chunk activation may discard orphaned air-block NBT; inject at the actual inspection boundary.
                chunk.setBlockEntityNbt(tag.copy());
                helper.assertTrue(!placer.tick(128), "Pending block entity must prevent completion");
            }
            catch (StructurePlacer.ForeignContentException expected) {
                helper.assertTrue(level.getBlockState(at).isAir() && chunk.getBlockEntitiesPos().contains(at), "Unknown block entity data must be preserved");
                done[0] = true; placer.close(); chunk.removeBlockEntity(at); helper.succeed();
            }
        });
    }
    @GameTest(template = "empty", timeoutTicks = 1000)
    public static void foreignEntityStillBlocksAnOtherwiseEmptySection(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY); var at = new BlockPos(42 * 1024, 64, 0);
        level.getChunkAt(at); var chunk = new net.minecraft.world.level.ChunkPos(at);
        level.setChunkForced(chunk.x, chunk.z, true);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(chunk.toLong()), "Waiting for entity IO"))
        .thenExecute(() -> {
            var pig = net.minecraft.world.entity.EntityType.PIG.create(level); pig.moveTo(at.getX() + .5, 64, .5, 0, 0); pig.setNoAi(true); pig.setNoGravity(true);
            helper.assertTrue(level.addFreshEntity(pig), "Foreign body inserted");
            var placer = new StructurePlacer(level, UUID.randomUUID(), List.of(new StructurePlacer.Write(at, Blocks.STONE.defaultBlockState())));
            var done = new boolean[1];
            helper.onEachTick(() -> {
                if (done[0]) { return; }
                try { helper.assertTrue(!placer.tick(128), "Foreign entity must stop placement"); }
                catch (StructurePlacer.ForeignContentException expected) {
                    helper.assertTrue(level.getBlockState(at).isAir() && pig.isAlive(), "Foreign body and world preserved");
                    done[0] = true; placer.close(); pig.discard(); level.setChunkForced(chunk.x, chunk.z, false); helper.succeed();
                }
            });
        });
    }
}
