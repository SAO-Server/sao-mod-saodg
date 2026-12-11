package cn.saodg.integration.sao;

import cn.saodg.api.PointsExperiencePort;
import cn.saodg.application.PointsExperienceSettlement;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.Objects;
import java.util.UUID;

/** Optional Core points payments. The saved projection also backs existing settlement receipts. */
public final class SaoPointsExperiencePort implements PointsExperiencePort {
    private static final ResourceLocation ORB = new ResourceLocation("sao_core", "points_experience");
    public boolean available() { return SaoCoreApiBridge.isLoaded() && ForgeRegistries.ENTITY_TYPES.containsKey(ORB); }
    public Source source(Entity entity) {
        if (!available() || !ORB.equals(ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()))
                || entity.isPassenger() || entity.isVehicle()) { return null; }
        var tag = entity.saveWithoutId(new CompoundTag());
        if (!tag.hasUUID("Owner") || !tag.contains("Points", Tag.TAG_INT) || tag.getInt("Points") < 1
                || !tag.getCompound("ForgeData").isEmpty() || tag.contains("ForgeCaps")) { return null; }
        return new Source(tag.getUUID("Owner"), tag.getInt("Points"));
    }
    private static CompoundTag checked(CompoundTag forgeData) {
        if (!forgeData.contains("sao_points", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.points.profile_pending"); }
        return forgeData.getCompound("sao_points").copy();
    }
    public CompoundTag profile(ServerPlayer player) { return checked(player.getPersistentData()); }
    public CompoundTag profileFromSave(CompoundTag save) { return checked(save.getCompound("ForgeData")); }
    public boolean eligible(ServerPlayer player) {
        return available() && SaoCoreApiBridge.pointsEligible(player);
    }
    public boolean full(ServerPlayer player) {
        return available() && SaoCoreApiBridge.pointsFull(player);
    }
    public boolean award(ServerPlayer player, int amount, UUID source) {
        if (!available()) { return false; }
        Objects.requireNonNull(source, "reward source");
        int granted = SaoCoreApiBridge.awardPoints(player, amount, source);
        // Core can record a fractional award or recognize a replay without granting whole points.
        return granted > 0 || PointsExperienceSettlement.hasReceipt(profile(player), source);
    }
}
