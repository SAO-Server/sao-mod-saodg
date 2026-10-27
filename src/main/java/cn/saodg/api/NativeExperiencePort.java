package cn.saodg.api;

import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** One native growth owner. Implementations must not add completion XP or replace its level calculation. */
public interface NativeExperiencePort {
    enum Receipt { NONE, MATCH, CONFLICT }
    enum Confirmation { CONFIRMED, UNCONFIRMED, CONFLICT }
    record Plan(CompoundTag before, String inventory, int expectedXp) {}
    boolean available();
    String id();
    String readiness(ServerPlayer player);
    Receipt receipt(ServerPlayer player, NativeExperienceRecord entry);
    Plan prepare(ServerPlayer player, NativeExperienceRecord entry) throws Exception;
    boolean saveBaseline(ServerPlayer player, NativeExperienceRecord entry, Plan plan) throws Exception;
    void apply(ServerPlayer player, NativeExperienceRecord entry) throws Exception;
    Confirmation saveAndConfirm(ServerPlayer player, NativeExperienceRecord entry) throws Exception;
    boolean freshBefore(ServerPlayer player, NativeExperienceRecord entry) throws Exception;
    void prune(ServerPlayer player, NativeExperienceRecord entry) throws Exception;
    default void committed(ServerPlayer player) throws Exception {}
}
