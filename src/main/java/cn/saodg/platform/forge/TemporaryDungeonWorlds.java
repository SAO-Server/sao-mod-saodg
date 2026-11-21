package cn.saodg.platform.forge;

import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.mixin.DungeonWorldAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongConsumer;

public final class TemporaryDungeonWorlds {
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
    private final DungeonStorageRetirement retirement = new DungeonStorageRetirement();

    public TemporaryDungeonWorlds(MinecraftServer server) {
        this.server = server;
        this.access = (DungeonWorldAccess) server;
    }

    public ServerLevel get(RunRecord run) { return worlds.get(run.id); }

    public boolean exists(RunRecord run) throws IOException {
        return DungeonStorageRetirement.verifyPath(directory(run, worldRoot()));
    }

    public ServerLevel open(RunRecord run, boolean fresh) throws IOException {
        var key = run.dimensionKey();
        if (run.dimensionDisposing || retirement.inProgress(run.id)) { throw new IOException("dungeon dimension is being disposed"); }
        Path root = worldRoot();
        Path folder = directory(run, root);
        if (server.getLevel(key) != null) { throw new IOException("dungeon dimension already loaded: " + key.location()); }
        if (fresh) {
            Files.createDirectories(folder.getParent());
            folder = directory(run, root);
            Files.createDirectory(folder);
            Files.writeString(folder.resolve(DungeonStorageRetirement.OWNER), run.id.toString(), java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        DungeonStorageRetirement.verifyOwner(folder, run.id);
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

    public void startDisposal(RunRecord run) throws IOException {
        if (!server.isSameThread() || !run.dimensionDisposing || retirement.inProgress(run.id)) {
            throw new IllegalStateException("dungeon disposal requires an inactive storage job and a server-thread disposal intent");
        }
        Path root = worldRoot();
        Path folder = directory(run, root);
        var target = new DungeonStorageRetirement.Target(root, folder, run.id, run.slot, run.regions);
        if (failedClosures.contains(run.id)) { throw new IOException("restart required after dungeon storage failed to close"); }
        boolean live = DungeonStorageRetirement.verifyPath(folder);
        if (DungeonStorageRetirement.verifyPath(target.retired()) && live) {
            throw new IOException("both live and retired dungeon folders exist: " + folder);
        }
        if (live) { DungeonStorageRetirement.verifyOwner(folder, run.id); }
        var world = worlds.get(run.id);
        if (world != server.getLevel(run.dimensionKey())) { throw new IOException("unexpected loaded dungeon dimension"); }
        if (world != null) {
            if (!live) { throw new IOException("loaded dungeon dimension folder is missing: " + folder); }
            if (!world.players().isEmpty()) { throw new IOException("players still in " + run.dimensionKey().location()); }
            world.save(null, true, false);
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(world));
            access.saodg$levels().remove(run.dimensionKey(), world);
            worlds.remove(run.id);
            server.markWorldsDirty();
            try { world.close(); }
            catch (IOException | RuntimeException error) { failedClosures.add(run.id); throw error; }
        }
        retirement.submit(target);
    }

    public boolean disposalInProgress(RunRecord run) { return retirement.inProgress(run.id); }

    public boolean pollDisposal(RunRecord run, LongConsumer diskTiming) throws IOException {
        var result = retirement.poll(run.id);
        if (result == null) { return false; }
        diskTiming.accept(result.nanos());
        if (result.failure() instanceof IOException error) { throw error; }
        if (result.failure() instanceof RuntimeException error) { throw error; }
        return true;
    }

    // The worker never accesses server state. Join before shutdown releases the world's storage session.
    public void stop() { retirement.close(); }

    private Path worldRoot() throws IOException { return server.getWorldPath(LevelResource.ROOT).toRealPath(); }

    private static Path directory(RunRecord run, Path root) throws IOException {
        if (run.dimensionNumber <= 0) { throw new IOException("cannot manage a permanent dimension"); }
        Path directory = root.resolve("dimensions/saodg").resolve(run.dimensionKey().location().getPath());
        DungeonStorageRetirement.verifyPathToRoot(root, directory);
        return directory;
    }
}
