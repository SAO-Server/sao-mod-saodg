package cn.saodg.platform.forge.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/** Non-living, transient marker with its own geometry; carries neither equipment nor inventory. */
public final class DungeonMarker extends Entity {
    private static final EntityDataAccessor<Integer> VARIANT = SynchedEntityData.defineId(DungeonMarker.class, EntityDataSerializers.INT);

    public DungeonMarker(EntityType<? extends DungeonMarker> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        setInvulnerable(true);
    }
    @Override protected void defineSynchedData() { entityData.define(VARIANT, 0); }
    public int variant() { return entityData.get(VARIANT); }
    public void appearance(String label) {
        entityData.set(VARIANT, switch (label) {
            case "saodg.marker.treasure" -> 1;
            case "saodg.marker.control" -> 2;
            case "saodg.marker.puzzle" -> 3;
            case "saodg.marker.reset" -> 4;
            case "saodg.marker.opened" -> 5;
            case "saodg.marker.clue" -> 6;
            default -> 0;
        });
    }
    @Override public boolean isPickable() { return true; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) { return false; }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
