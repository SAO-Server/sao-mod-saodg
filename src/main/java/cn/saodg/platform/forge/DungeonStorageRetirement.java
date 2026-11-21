package cn.saodg.platform.forge;

import cn.saodg.infrastructure.persistence.RunRecord;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Disk work starts only after the server has closed the level and its storage. */
final class DungeonStorageRetirement implements AutoCloseable {
    static final String OWNER = "saodg-run";
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

    record Target(Path root, Path folder, UUID run, int slot, List<RunRecord.Region> regions) {
        Target { regions = List.copyOf(regions); }
        Path retired() { return folder.resolveSibling("retired_" + folder.getFileName()); }
    }

    record Result(long nanos, Exception failure) {}

    private final ExecutorService worker;
    // Server-thread polling. Each job holds its run's slot until completion, bounding the queue.
    private final Map<UUID, CompletableFuture<Result>> jobs = new HashMap<>();

    DungeonStorageRetirement() {
        this(Executors.newSingleThreadExecutor(task -> {
            var thread = new Thread(task, "SAODG dungeon storage retirement");
            thread.setDaemon(true);
            return thread;
        }));
    }

    DungeonStorageRetirement(ExecutorService worker) { this.worker = worker; }

    void submit(Target target) {
        if (inProgress(target.run())) { throw new IllegalStateException("dungeon storage disposal already submitted"); }
        jobs.put(target.run(), CompletableFuture.supplyAsync(() -> {
            long started = System.nanoTime();
            try {
                retire(target);
                return new Result(System.nanoTime() - started, null);
            } catch (IOException | RuntimeException error) {
                return new Result(System.nanoTime() - started, error);
            }
        }, worker));
    }

    boolean inProgress(UUID run) { return jobs.containsKey(run); }

    Result poll(UUID run) {
        var job = jobs.get(run);
        if (job == null || !job.isDone()) { return null; }
        jobs.remove(run);
        return job.getNow(null);
    }

    @Override
    public void close() {
        worker.shutdown();
        boolean interrupted = false;
        try {
            while (!worker.isTerminated()) {
                try { worker.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS); }
                catch (InterruptedException error) { interrupted = true; }
            }
        } finally {
            if (interrupted) { Thread.currentThread().interrupt(); }
        }
    }

    private static void retire(Target target) throws IOException {
        Path folder = target.folder();
        Path retired = target.retired();
        verifyPathToRoot(target.root(), folder);
        boolean live = verifyPath(folder);
        if (verifyPath(retired) && live) { throw new IOException("both live and retired dungeon folders exist: " + folder); }
        if (live) {
            verifyOwner(folder, target.run());
            verifyTree(folder, null);
            verifyOutsideManifest(folder.resolve("entities"), "Entities", target);
            verifyOutsideManifest(folder.resolve("region"), "block_entities", target);
            Files.move(folder, retired, StandardCopyOption.ATOMIC_MOVE);
        }
        if (!verifyPath(retired)) { return; }
        // A retired tree passed the audit before rename. Keep its owner marker through partial deletion.
        List<Path> paths = new ArrayList<>();
        verifyTree(retired, paths);
        Path marker = retired.resolve(OWNER);
        if (!paths.isEmpty() || verifyPath(marker)) {
            verifyOwner(retired, target.run());
            for (Path path : paths) { Files.delete(path); }
            Files.delete(marker);
        }
        Files.delete(retired);
    }

    private static void verifyTree(Path folder, List<Path> paths) throws IOException {
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            private void verify(Path path) throws IOException {
                if (!path.toRealPath().equals(path)) { throw new IOException("unexpected linked dungeon data: " + path); }
            }
            @Override public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attributes) throws IOException {
                verify(path);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) throws IOException {
                verify(path);
                if (paths != null && !path.equals(folder.resolve(OWNER))) { paths.add(path); }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException {
                if (error != null) { throw error; }
                if (paths != null && !path.equals(folder)) { paths.add(path); }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void verifyOutsideManifest(Path directory, String assetTag, Target target) throws IOException {
        if (!verifyPath(directory)) { return; }
        try (var files = Files.newDirectoryStream(directory, "*.mca")) {
            for (Path path : files) {
                var name = REGION_FILE.matcher(path.getFileName().toString());
                if (!name.matches()) { throw new IOException("unexpected dungeon region file: " + path); }
                int startX = Math.multiplyExact(Integer.parseInt(name.group(1)), 32);
                int startZ = Math.multiplyExact(Integer.parseInt(name.group(2)), 32);
                try (var region = new RegionFile(path, directory, false)) {
                    for (int x = 0; x < 32; x++) {
                        for (int z = 0; z < 32; z++) {
                            var chunk = new ChunkPos(startX + x, startZ + z);
                            if (!region.hasChunk(chunk) || inManifest(target, chunk)) { continue; }
                            try (var input = region.getChunkDataInputStream(chunk)) {
                                if (input == null) { throw new IOException("unreadable dungeon chunk: " + chunk); }
                                var data = NbtIo.read(input, new NbtAccounter(64L * 1024 * 1024));
                                if (data.contains(assetTag) && (!data.contains(assetTag, Tag.TAG_LIST) || !((ListTag) data.get(assetTag)).isEmpty())) {
                                    throw new StructurePlacer.ForeignContentException("cleanup found saved assets outside the room manifest: " + chunk);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean inManifest(Target target, ChunkPos chunk) {
        return target.regions().stream().anyMatch(region -> {
            int stride = region.stride();
            int x = target.slot() * 1024 + region.cell().x() * stride;
            int z = region.cell().z() * stride;
            return chunk.x >= (x >> 4) && chunk.x <= ((x + stride - 1) >> 4)
                    && chunk.z >= (z >> 4) && chunk.z <= ((z + stride - 1) >> 4);
        });
    }

    static void verifyPathToRoot(Path root, Path directory) throws IOException {
        if (!verifyPath(root)) { throw new IOException("dungeon world root is missing: " + root); }
        for (Path path = directory; !path.equals(root); path = path.getParent()) { verifyPath(path); }
    }

    static boolean verifyPath(Path path) throws IOException {
        try { Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException absent) { return false; }
        if (!path.toRealPath().equals(path)) { throw new IOException("linked dungeon dimension path: " + path); }
        return true;
    }

    static void verifyOwner(Path folder, UUID run) throws IOException {
        Path marker = folder.resolve(OWNER);
        String expected = run.toString();
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                || Files.size(marker) != expected.length() || !Files.readString(marker).equals(expected)) {
            throw new IOException("dungeon dimension ownership could not be verified: " + folder);
        }
    }
}
