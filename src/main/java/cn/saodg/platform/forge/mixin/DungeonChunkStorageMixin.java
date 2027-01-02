package cn.saodg.platform.forge.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.storage.ChunkStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Guard against vanilla 1.20.1 IOWorker.loadAsync vs RegionFileStorage.write ConcurrentModificationException
 * (MC-265291): IOWorker returns live pending-write CompoundTag instances without copying, while upgradeChunkTag
 * mutates the root map ("__context") on a background executor thread as IO-Worker serializes the same CompoundTag
 * to disk, producing a truncated chunk entry in the region file.
 */
@Mixin(ChunkStorage.class)
public abstract class DungeonChunkStorageMixin {
    @ModifyVariable(
            method = "upgradeChunkTag(Lnet/minecraft/resources/ResourceKey;Ljava/util/function/Supplier;Lnet/minecraft/nbt/CompoundTag;Ljava/util/Optional;)Lnet/minecraft/nbt/CompoundTag;",
            at = @At("HEAD"),
            argsOnly = true
    )
    private CompoundTag saodg$copyBeforeUpgrade(CompoundTag tag) {
        return tag == null ? null : tag.copy();
    }
}
