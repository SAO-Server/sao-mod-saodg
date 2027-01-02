package cn.saodg.integration.kubejs;

import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

/** Read-only owner evidence. Removing an optional script engine cannot erase a market obligation. */
final class ExternalAssetHistory {
    static boolean hasReceipt(CompoundTag root) {
        if (root == null || !root.contains("PlayerPersisted")) { return false; }
        if (!root.contains("PlayerPersisted", Tag.TAG_COMPOUND)) { return true; }
        return root.getCompound("PlayerPersisted").contains("sao_market_receipt_v2");
    }
    static boolean fromFile(CompoundTag file) {
        if (file == null) { return false; }
        for (String key : new String[] {"ForgeData", "KubeJSPersistentData"}) {
            if (file.contains(key) && !file.contains(key, Tag.TAG_COMPOUND)) { return true; }
            if (hasReceipt(file.getCompound(key))) { return true; }
        }
        return false;
    }
    static boolean required(ServerPlayer player) {
        if (hasReceipt(player.getPersistentData())) { return true; }
        try {
            // NoMixinException/default allocation is avoided by reading KubeJS's nullable raw root.
            Object raw = player.getClass().getMethod("kjs$getRawPersistentData").invoke(player);
            if (raw != null && !(raw instanceof CompoundTag)) { return true; }
            if (hasReceipt((CompoundTag) raw)) { return true; }
        } catch (NoSuchMethodException absent) { /* Optional engine removed: inspect its retained player-file data below. */ }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
            cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG KubeJS persistent data inspection failed for player {}; requiring external asset fence", player.getUUID(), unreadable);
            return true;
        }
        try {
            var file = PlayerSaveBarrier.nativeFiles(player.server).read(player.getUUID());
            if (file != null && (!file.hasUUID("UUID") || !file.getUUID("UUID").equals(player.getUUID()))) { return true; }
            return fromFile(file);
        }
        catch (Exception | LinkageError unreadable) {
            cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG player file external asset history inspection failed for player {}; requiring external asset fence", player.getUUID(), unreadable);
            return true;
        }
    }
    private ExternalAssetHistory() {}
}
