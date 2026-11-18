package cn.saodg.platform.forge;

import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.mixin.DungeonWorldAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class TemporaryDungeonWorlds {
    private static final String OWNER = "saodg-run";
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final ChunkProgressListener NO_PROGRESS = new ChunkProgressListener() {
        @Override public void updateSpawnPos(ChunkPos pos) {}
        @Override public void onStatusChange(ChunkPos pos, ChunkStatus status) {}
        @Override public void start() {}
        @Override public void stop() {}
    };
    private final MinecraftServer server;
    private final DungeonWorldAccess access;
    private final Map<UUID, ServerLevel> worlds = new HashMap<>();
    private final Set<UUID> failedClosures = new HashSet<>();

    public TemporaryDungeonWorlds(MinecraftServer server) {
        this.server = server;
        this.access = (DungeonWorldAccess) server;
    }

    public ServerLevel get(RunRecord run) { return worlds.get(run.id); }

    public boolean exists(RunRecord run) throws IOException {
        return Files.exists(directory(run), LinkOption.NOFOLLOW_LINKS);
    }

    public ServerLevel open(RunRecord run, boolean fresh) throws IOException {
        var key = run.dimensionKey();
        Path folder = directory(run);
        if (server.getLevel(key) != null) { throw new IOException("dungeon dimension already loaded: " + key.location()); }
        if (fresh) {
            Files.createDirectories(folder.getParent());
            folder = directory(run);
            Files.createDirectory(folder);
            Files.writeString(folder.resolve(OWNER), run.id.toString(), java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        verifyOwner(folder, run);
        var template = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM)
                .getOrThrow(ResourceKey.create(Registries.LEVEL_STEM, InstanceServiceDimension.KEY.location()));
        var worldData = server.getWorldData();
        var stem = new LevelStem(template.type(), template.generator());
        var world = new ServerLevel(server, access.saodg$executor(), access.saodg$storage(),
                new DerivedLevelData(worldData, worldData.overworldData()), key, stem, NO_PROGRESS,
                false, net.minecraft.world.level.biome.BiomeManager.obfuscateSeed(worldData.worldGenOptions().seed()),
                List.of(), false, server.overworld().getRandomSequences());
        access.saodg$levels().put(key, world);
        worlds.put(run.id, world);
        server.markWorldsDirty();
        MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(world));
        return world;
    }

    public void dispose(RunRecord run) throws IOException {
        Path folder = directory(run);
        Path retired = folder.resolveSibling("retired_" + folder.getFileName());
        verifyPath(retired);
        if (failedClosures.contains(run.id)) { throw new IOException("restart required after dungeon storage failed to close"); }
        if (Files.exists(retired, LinkOption.NOFOLLOW_LINKS) && Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("both live and retired dungeon folders exist: " + folder);
        }
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) { verifyOwner(folder, run); }
        var world = worlds.get(run.id);
        if (world != server.getLevel(run.dimensionKey())) { throw new IOException("unexpected loaded dungeon dimension"); }
        if (world != null) {
            if (!world.players().isEmpty()) { throw new IOException("players still in " + run.dimensionKey().location()); }
            world.save(null, true, false);
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(world));
            access.saodg$levels().remove(run.dimensionKey(), world);
            worlds.remove(run.id);
            server.markWorldsDirty();
            try { world.close(); }
            catch (IOException | RuntimeException error) { failedClosures.add(run.id); throw error; }
        }
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            verifyTree(folder);
            verifyOutsideManifest(folder.resolve("entities"), "Entities", run);
            verifyOutsideManifest(folder.resolve("region"), "block_entities", run);
            Files.move(folder, retired, StandardCopyOption.ATOMIC_MOVE);
        }
        if (!Files.exists(retired, LinkOption.NOFOLLOW_LINKS)) { return; }
        List<Path> paths = verifyTree(retired);
        if (!paths.isEmpty() || Files.exists(retired.resolve(OWNER), LinkOption.NOFOLLOW_LINKS)) {
            verifyOwner(retired, run);
            for (Path path : paths) { Files.delete(path); }
            Files.delete(retired.resolve(OWNER));
        }
        Files.delete(retired);
    }

    private List<Path> verifyTree(Path folder) throws IOException {
        List<Path> paths = new ArrayList<>();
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
                if (!path.equals(folder.resolve(OWNER))) { paths.add(path); }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException {
                if (error != null) { throw error; }
                if (!path.equals(folder)) { paths.add(path); }
                return FileVisitResult.CONTINUE;
            }
        });
        return paths;
    }

    private void verifyOutsideManifest(Path directory, String assetTag, RunRecord run) throws IOException {
        if (!Files.isDirectory(directory)) { return; }
        try (var files = Files.newDirectoryStream(directory, "*.mca")) {
            for (Path path : files) {
                var name = REGION_FILE.matcher(path.getFileName().toString());
                if (!name.matches()) { throw new IOException("unexpected dungeon region file: " + path); }
                int startX = Math.multiplyExact(Integer.parseInt(name.group(1)), 32);
                int startZ = Math.multiplyExact(Integer.parseInt(name.group(2)), 32);
                try (var region = new RegionFile(path, directory, false)) {
                    for (int x = startX; x < startX + 32; x++) {
                        for (int z = startZ; z < startZ + 32; z++) {
                            var chunk = new ChunkPos(x, z);
                            if (!region.hasChunk(chunk) || inManifest(run, chunk)) { continue; }
                            try (var input = region.getChunkDataInputStream(chunk)) {
                                if (input == null) { throw new IOException("unreadable dungeon chunk: " + chunk); }
                                var data = NbtIo.read(input, new NbtAccounter(64L * 1024 * 1024));
                                if (data.contains(assetTag) && (!data.contains(assetTag, Tag.TAG_LIST) || !((net.minecraft.nbt.ListTag) data.get(assetTag)).isEmpty())) {
                                    throw new StructurePlacer.ForeignContentException("cleanup found saved assets outside the room manifest: " + chunk);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean inManifest(RunRecord run, ChunkPos chunk) {
        return run.regions.stream().anyMatch(region -> {
            int stride = region.stride();
            int x = run.slot * 1024 + region.cell().x() * stride;
            int z = region.cell().z() * stride;
            return chunk.x >= (x >> 4) && chunk.x <= ((x + stride - 1) >> 4)
                    && chunk.z >= (z >> 4) && chunk.z <= ((z + stride - 1) >> 4);
        });
    }
    private Path directory(RunRecord run) throws IOException {
        if (run.dimensionNumber <= 0) { throw new IOException("cannot manage a permanent dimension"); }
        Path root = server.getWorldPath(LevelResource.ROOT).toRealPath();
        Path directory = root.resolve("dimensions/saodg").resolve(run.dimensionKey().location().getPath());
        for (Path path = directory; !path.equals(root); path = path.getParent()) {
            verifyPath(path);
        }
        return directory;
    }

    private void verifyPath(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !path.toRealPath().equals(path)) {
            throw new IOException("linked dungeon dimension path: " + path);
        }
    }

    private static void verifyOwner(Path folder, RunRecord run) throws IOException {
        Path marker = folder.resolve(OWNER);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) || !Files.readString(marker).equals(run.id.toString())) {
            throw new IOException("dungeon dimension ownership could not be verified: " + folder);
        }
    }
}
