package cn.saodg.platform.forge.entity;

import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/** Presentation of a journal-owned team key. It is never an inventory item or ordinary drop. */
public final class DungeonKey extends Entity implements ItemSupplier {
    public static final int AUTO_PICKUP_TICKS = 100;
    public static final double PICKUP_RADIUS = 2.0;

    public DungeonKey(EntityType<? extends DungeonKey> type, Level level) {
        super(type, level); noPhysics = true; setNoGravity(true);
    }
    @Override protected void defineSynchedData() {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
    @Override public ItemStack getItem() { return new ItemStack(SaodgRegistries.DUNGEON_KEY_ITEM.get()); }
    @Override public boolean isPickable() { return false; }
}
