package cn.saodg.platform.forge;

import cn.saodg.domain.layout.Cell;
import cn.saodg.infrastructure.persistence.RunRecord;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonStorageRetirementTest {
    @TempDir Path directory;

    @Test
    void largeDiskAuditYieldsAndPreservesForeignSavedChunksUntilAnExplicitRetry() throws Exception {
        var target = target();
        for (int group = 0; group < 16; group++) {
            var files = Files.createDirectory(target.folder().resolve("fixture-" + group));
            for (int entry = 0; entry < 64; entry++) { Files.createFile(files.resolve("chunk-" + entry)); }
        }
        Path regionFolder = Files.createDirectory(target.folder().resolve("region"));
        Path regionPath = regionFolder.resolve("r.1.0.mca");
        var asset = new CompoundTag();
        asset.putString("id", "minecraft:chest");
        var assets = new ListTag();
        assets.add(asset);
        var foreign = new CompoundTag();
        foreign.put("block_entities", assets);
        writeOutsideManifestChunk(regionPath, foreign);
        byte[] original = Files.readAllBytes(regionPath);

        ExecutorService worker = Executors.newSingleThreadExecutor();
        var release = new CountDownLatch(1);
        worker.submit(() -> { release.await(); return null; });
        try (var retirement = new DungeonStorageRetirement(worker)) {
            try {
                retirement.submit(target);
                assertTrue(retirement.inProgress(target.run()));
                assertNull(retirement.poll(target.run()), "A server tick must be able to poll while disk work is unavailable");
                assertTrue(Files.exists(target.folder()));
            } finally {
                release.countDown();
            }
            var refused = resultAfterQueuedWork(retirement, worker, target);
            assertInstanceOf(StructurePlacer.ForeignContentException.class, refused.failure());
            assertTrue(refused.nanos() > 0);
            assertArrayEquals(original, Files.readAllBytes(regionPath));
            assertTrue(Files.exists(target.folder().resolve("fixture-15/chunk-63")));
            assertFalse(Files.exists(target.retired()));

            writeOutsideManifestChunk(regionPath, new CompoundTag());
            retirement.submit(target);
            var retried = resultAfterQueuedWork(retirement, worker, target);
            assertNull(retried.failure());
            assertFalse(Files.exists(target.folder()));
            assertFalse(Files.exists(target.retired()));
        }
    }

    @Test
    void restartResumesOwnedRetiredTreeAndRefusesConflictingLiveTree() throws Exception {
        var target = target();
        Files.writeString(target.folder().resolve("remaining.dat"), "already audited");
        Files.move(target.folder(), target.retired(), StandardCopyOption.ATOMIC_MOVE);
        Files.createDirectory(target.folder());
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (var retirement = new DungeonStorageRetirement(worker)) {
            retirement.submit(target);
            assertInstanceOf(IOException.class, resultAfterQueuedWork(retirement, worker, target).failure());
            assertTrue(Files.exists(target.retired().resolve("remaining.dat")));
            assertTrue(Files.exists(target.folder()));

            Files.delete(target.folder());
            retirement.submit(target);
            assertNull(resultAfterQueuedWork(retirement, worker, target).failure());
            assertFalse(Files.exists(target.retired()));
        }
    }

    private DungeonStorageRetirement.Target target() throws IOException {
        var root = directory.toRealPath();
        var folder = Files.createDirectories(root.resolve("dimensions/saodg/dungeon1"));
        UUID run = new UUID(7, 1);
        Files.writeString(folder.resolve(DungeonStorageRetirement.OWNER), run.toString());
        return new DungeonStorageRetirement.Target(root, folder, run, 0, List.of(new RunRecord.Region(0, new Cell(0, 0), 8)));
    }

    private static void writeOutsideManifestChunk(Path path, CompoundTag tag) throws IOException {
        try (var region = new RegionFile(path, path.getParent(), false);
             var output = region.getChunkDataOutputStream(new ChunkPos(33, 1))) {
            NbtIo.write(tag, output);
        }
    }

    private static DungeonStorageRetirement.Result resultAfterQueuedWork(
            DungeonStorageRetirement retirement, ExecutorService worker, DungeonStorageRetirement.Target target) throws Exception {
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        var result = retirement.poll(target.run());
        assertFalse(retirement.inProgress(target.run()));
        return result;
    }
}
