package cn.saodg.platform.forge;

import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;

public final class PlayerReturnConfirmation {
    public static void saveAndConfirm(ServerPlayer player, ReturnLocation expected) throws Exception {
        var barrier = PlayerSaveBarrier.nativeFiles(player.server); barrier.save(player); var disk = barrier.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { throw new IOException("return player identity unconfirmed"); }
        var pos = disk.getList("Pos", Tag.TAG_DOUBLE);
        if (pos.size() != 3 || !disk.getString("Dimension").equals(expected.dimension().location().toString())
                || disk.getInt("playerGameType") != expected.gameMode().getId() || Math.abs(pos.getDouble(0) - player.getX()) > .01
                || Math.abs(pos.getDouble(1) - player.getY()) > .01 || Math.abs(pos.getDouble(2) - player.getZ()) > .01) {
            throw new IOException("return player location/mode unconfirmed");
        }
    }
    private PlayerReturnConfirmation() {}
}
