package cn.saodg.infrastructure.persistence;

import cn.saodg.api.CompanionPort;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.util.UUID;

/** A bounded journal entry; confirmed history never grants entity authority again. */
public final class CompanionLease {
    public enum Purpose { PRE_ENTRY, INSTANCE }
    public enum State { ACTIVE, RETURN_INTENT, CONFIRMED, CONFLICT }
    public final UUID id;
    public final CompanionPort.Binding binding;
    public final Purpose purpose;
    public State state;
    public BlockPos position;
    public int room;
    public boolean nativeEndObserved;
    public CompanionLease(UUID id, CompanionPort.Binding binding, Purpose purpose, State state, BlockPos position, int room) {
        if (id == null || binding == null || purpose == null || state == null || position == null || room < -1 || room >= 36
                || Math.abs((long) position.getX()) > 30000000 || Math.abs((long) position.getZ()) > 30000000 || position.getY() < -2048 || position.getY() > 2048) {
            throw new IllegalArgumentException("invalid companion lease");
        }
        this.id = id; this.binding = binding; this.purpose = purpose; this.state = state; this.position = position.immutable(); this.room = room;
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", id); tag.putUUID("owner", binding.owner()); tag.putUUID("entity", binding.entity());
        tag.putString("type", binding.entityType()); tag.putString("port", binding.port()); tag.put("token", binding.token());
        tag.putString("purpose", purpose.name()); tag.putString("state", state.name()); tag.putInt("room", room);
        tag.putBoolean("native_end_observed", nativeEndObserved);
        tag.putInt("x", position.getX()); tag.putInt("y", position.getY()); tag.putInt("z", position.getZ()); return tag;
    }
    public static CompanionLease load(CompoundTag tag) throws IOException {
        try {
            if (tag.getInt("schema") != 1 || !tag.hasUUID("id") || !tag.hasUUID("owner") || !tag.hasUUID("entity") || !tag.contains("token", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("unknown companion schema/identity");
            }
            CompanionLease lease = new CompanionLease(tag.getUUID("id"), new CompanionPort.Binding(tag.getUUID("owner"), tag.getUUID("entity"),
                    tag.getString("type"), tag.getString("port"), tag.getCompound("token")), Purpose.valueOf(tag.getString("purpose")), State.valueOf(tag.getString("state")),
                    new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")), tag.getInt("room"));
            lease.nativeEndObserved = tag.getBoolean("native_end_observed"); return lease;
        } catch (RuntimeException error) { throw new IOException("corrupt companion lease preserved", error); }
    }
}
