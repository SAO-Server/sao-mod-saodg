package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.util.UUID;

/** Adapter boundary permits explicit failed-save testing without editing real player files. */
public interface PlayerSaveBarrier {
    void save(ServerPlayer player) throws Exception;
    CompoundTag read(UUID player) throws Exception;

    static PlayerSaveBarrier singlePlayerFiles(MinecraftServer server) {
        var files = nativeFiles(server);
        return new PlayerSaveBarrier() {
            @Override public void save(ServerPlayer player) { ((cn.saodg.platform.forge.mixin.PlayerSaveAccess) server.getPlayerList()).saodg$savePlayer(player); }
            @Override public CompoundTag read(UUID player) throws Exception { return files.read(player); }
        };
    }

    static PlayerSaveBarrier nativeFiles(MinecraftServer server) {
        return new PlayerSaveBarrier() {
            @Override public void save(ServerPlayer player) { server.getPlayerList().saveAll(); }
            @Override public CompoundTag read(UUID player) throws Exception {
                var path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player + ".dat");
                if (!Files.isRegularFile(path)) { return null; }
                if (Files.size(path) > 32L * 1024 * 1024) { throw new java.io.IOException("oversized player file"); }
                return AtomicNbtStore.decode(Files.readAllBytes(path));
            }
        };
    }
}
