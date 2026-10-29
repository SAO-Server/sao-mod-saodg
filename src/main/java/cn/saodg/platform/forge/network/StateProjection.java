package cn.saodg.platform.forge.network;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Shared projection reducer with no client classes; all gameplay authority remains on the server. */
public final class StateProjection {
    public enum Result { APPLIED, IGNORED, GAP }
    private static final UUID EMPTY = new UUID(0, 0);
    private CompoundTag data = new CompoundTag();
    private UUID stream = EMPTY;
    private long revision;

    public CompoundTag data() { return data; }
    public long revision() { return revision; }
    public Result accept(StateUpdate packet) {
        // Retransmissions and older revisions must not trigger a redundant resync or mutate the cache.
        if (stream.equals(packet.stream()) && packet.revision() <= revision) { return Result.IGNORED; }
        if (!packet.full() && (!stream.equals(packet.stream()) || packet.base() != revision)) { return Result.GAP; }
        if (packet.full()) { data = new CompoundTag(); stream = packet.stream(); }
        packet.removed().forEach(data::remove);
        for (String key : packet.changed().getAllKeys()) { data.put(key, packet.changed().get(key).copy()); }
        revision = packet.revision(); return Result.APPLIED;
    }
    public void clear() { data = new CompoundTag(); stream = EMPTY; revision = 0; }
}
