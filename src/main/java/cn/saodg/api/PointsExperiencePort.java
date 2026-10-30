package cn.saodg.api;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Native attribute-point XP owner, separate from SAO character XP. */
public interface PointsExperiencePort {
    record Source(java.util.UUID player, int amount) {}
    boolean available();
    Source source(Entity entity);
    CompoundTag profile(ServerPlayer player);
    CompoundTag profileFromSave(CompoundTag playerSave);
    boolean eligible(ServerPlayer player);
    boolean full(ServerPlayer player);
    boolean award(ServerPlayer player, int amount, java.util.UUID source);
}
