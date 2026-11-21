package cn.saodg.platform.forge;

import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;

public final class PlayerReturnConfirmation {
    public static void saveAndConfirm(ServerPlayer player, ReturnLocation expected, String... personalMarkers) throws IOException {
        CompoundTag root = player.getPersistentData();
        Tag previous = root.get(Player.PERSISTED_NBT_TAG);
        if (personalMarkers.length > 0) {
            if (previous != null && !(previous instanceof CompoundTag)) { throw new IOException("saodg.error.return_pending"); }
            var persisted = root.getCompound(Player.PERSISTED_NBT_TAG).copy();
            if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) {
                throw new IOException("saodg.error.return_pending");
            }
            var dungeon = persisted.getCompound("saodg");
            for (String marker : personalMarkers) { dungeon.remove(marker); }
            persisted.put("saodg", dungeon);
            root.put(Player.PERSISTED_NBT_TAG, persisted);
        }
        try {
            var barrier = PlayerSaveBarrier.singlePlayerFiles(player.server);
            barrier.save(player);
            confirm(player, expected, barrier.read(player.getUUID()), personalMarkers);
        } catch (Exception error) {
            if (personalMarkers.length > 0) {
                if (previous == null) { root.remove(Player.PERSISTED_NBT_TAG); }
                else { root.put(Player.PERSISTED_NBT_TAG, previous); }
            }
            if (error instanceof IOException failure) { throw failure; }
            throw new IOException("returned player save could not be confirmed", error);
        }
    }

    private static void confirm(ServerPlayer player, ReturnLocation expected, CompoundTag disk, String[] personalMarkers) throws IOException {
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) {
            throw new IOException("return player identity unconfirmed");
        }
        var pos = disk.getList("Pos", Tag.TAG_DOUBLE);
        if (pos.size() != 3 || !disk.getString("Dimension").equals(expected.dimension().location().toString())
                || !disk.contains("playerGameType", Tag.TAG_INT) || disk.getInt("playerGameType") != expected.gameMode().getId()
                || !sameCoordinate(pos.getDouble(0), player.getX()) || !sameCoordinate(pos.getDouble(1), player.getY())
                || !sameCoordinate(pos.getDouble(2), player.getZ())) {
            throw new IOException("return player location/mode unconfirmed");
        }
        var dungeon = disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
        for (String marker : personalMarkers) {
            if (dungeon.contains(marker)) { throw new IOException("return player marker still on disk"); }
        }
    }

    private static boolean sameCoordinate(double saved, double current) { return Math.abs(saved - current) <= .01; }

    private PlayerReturnConfirmation() {}
}
