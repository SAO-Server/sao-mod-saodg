package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.UUID;

/** Projectile authority is fixed at an observed server birth, independently of later owner lookups. */
public final class ProjectileLease {
    public enum State { ACTIVE, RETIRED, HELD }
    public final UUID id, parent, player, nonce;
    public final String entityType, capabilities;
    public final boolean disposable;
    public final long born, expires;
    public State state = State.ACTIVE;
    public int room;
    public Vec3 position;
    public String initialItemHash = "";
    public UUID debitGroup;
    public long debitSequence;
    public boolean debitConfirmed, serverGift;
    public ProjectileLease(UUID id, UUID parent, UUID player, UUID nonce, String entityType, String capabilities, boolean disposable,
                           long born, long expires, int room, Vec3 position) {
        if (id == null || parent == null || id.equals(parent) || nonce == null || entityType == null || !entityType.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")
                || capabilities == null || !capabilities.matches("[0-9a-f]{64}") || born < 0 || expires <= born || expires - born > 12000
                || room < 0 || room >= 36 || position == null || !Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)
                || Math.abs(position.x) > 30000000 || Math.abs(position.z) > 30000000 || position.y < -2048 || position.y > 2048) { throw new IllegalArgumentException("invalid projectile lease"); }
        this.id = id; this.parent = parent; this.player = player; this.nonce = nonce; this.entityType = entityType; this.capabilities = capabilities;
        this.disposable = disposable; this.born = born; this.expires = expires; this.room = room; this.position = position;
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("id", id); tag.putUUID("parent", parent); if (player != null) { tag.putUUID("player", player); }
        tag.putUUID("nonce", nonce); tag.putString("type", entityType); tag.putString("caps", capabilities); tag.putBoolean("disposable", disposable);
        tag.putLong("born", born); tag.putLong("expires", expires); tag.putString("state", state.name()); tag.putInt("room", room);
        tag.putString("initial_pickup_hash", initialItemHash);
        if (debitGroup != null) { tag.putUUID("debit_group", debitGroup); }
        tag.putLong("debit_sequence", debitSequence); tag.putBoolean("debit_confirmed", debitConfirmed); tag.putBoolean("server_gift", serverGift);
        tag.putDouble("x", position.x); tag.putDouble("y", position.y); tag.putDouble("z", position.z); return tag;
    }
    public static ProjectileLease load(CompoundTag tag) throws IOException {
        try {
            if (tag.getInt("schema") != 1 || !tag.hasUUID("id") || !tag.hasUUID("parent") || !tag.hasUUID("nonce") || !tag.contains("disposable", Tag.TAG_BYTE)) {
                throw new IllegalArgumentException("unknown projectile schema/identity");
            }
            if (tag.contains("player") && !tag.hasUUID("player") || !tag.contains("born", Tag.TAG_LONG) || !tag.contains("expires", Tag.TAG_LONG)
                    || !tag.contains("room", Tag.TAG_INT) || !tag.contains("x", Tag.TAG_DOUBLE) || !tag.contains("y", Tag.TAG_DOUBLE) || !tag.contains("z", Tag.TAG_DOUBLE)
                    || !tag.contains("type", Tag.TAG_STRING) || !tag.contains("caps", Tag.TAG_STRING) || !tag.contains("state", Tag.TAG_STRING)) {
                throw new IllegalArgumentException("invalid projectile field types");
            }
            var lease = new ProjectileLease(tag.getUUID("id"), tag.getUUID("parent"), tag.hasUUID("player") ? tag.getUUID("player") : null, tag.getUUID("nonce"),
                    tag.getString("type"), tag.getString("caps"), tag.getBoolean("disposable"), tag.getLong("born"), tag.getLong("expires"), tag.getInt("room"),
                    new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z")));
            lease.state = State.valueOf(tag.getString("state")); lease.initialItemHash = tag.getString("initial_pickup_hash");
            if (tag.contains("initial_pickup_hash") && !tag.contains("initial_pickup_hash", Tag.TAG_STRING)
                    || !lease.initialItemHash.isEmpty() && !ItemReturnRecord.hash(lease.initialItemHash)) { throw new IllegalArgumentException("invalid projectile pickup fingerprint"); }
            lease.debitGroup = tag.hasUUID("debit_group") ? tag.getUUID("debit_group") : null;
            lease.debitSequence = tag.getLong("debit_sequence"); lease.debitConfirmed = tag.getBoolean("debit_confirmed"); lease.serverGift = tag.getBoolean("server_gift");
            if (tag.contains("debit_group") && !tag.hasUUID("debit_group") || lease.debitSequence < 0 || lease.debitGroup == null && lease.debitSequence != 0
                    || lease.debitGroup != null && lease.debitSequence <= 0 || lease.serverGift && lease.debitGroup != null || lease.debitConfirmed && lease.debitGroup == null
                    || tag.contains("debit_sequence") && !tag.contains("debit_sequence", Tag.TAG_LONG)
                    || tag.contains("debit_confirmed") && !tag.contains("debit_confirmed", Tag.TAG_BYTE)
                    || tag.contains("server_gift") && !tag.contains("server_gift", Tag.TAG_BYTE)) { throw new IllegalArgumentException("invalid projectile debit proof"); }
            return lease;
        } catch (RuntimeException error) { throw new IOException("corrupt projectile lease preserved", error); }
    }
}
