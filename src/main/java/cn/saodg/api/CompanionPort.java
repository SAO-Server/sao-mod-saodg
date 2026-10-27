package cn.saodg.api;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The companion's original owner proves deployment and performs storage; the dungeon only leases it. */
public interface CompanionPort {
    record Binding(UUID owner, UUID entity, String entityType, String port, CompoundTag token) {
        public Binding {
            if (owner == null || entity == null || entityType == null || !entityType.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")
                    || port == null || !port.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+") || token == null || token.isEmpty() || token.size() > 16) {
                throw new IllegalArgumentException("invalid companion identity");
            }
            token = token.copy();
        }
        @Override public CompoundTag token() { return token.copy(); }
    }
    enum Recall { CONFIRMED, WAITING, CONFLICT, UNAVAILABLE }
    String id();
    default boolean supports(String port) { return id().equals(port); }
    boolean detected();
    boolean available();
    default java.util.Map<String, String> diagnostics() { return java.util.Map.of("port", id(), "state", available() ? "DETECTED_UNVERIFIED" : detected() ? "UNSUPPORTED" : "UNAVAILABLE"); }
    default boolean sameAsset(Binding first, Binding second) { return first.equals(second); }
    default Optional<Binding> born(Entity entity, ServerPlayer owner, long duration) throws Exception { return Optional.empty(); }
    default boolean allowNativeEnd(Entity entity) throws Exception { return true; }
    default Optional<Binding> observedEnd(Entity entity) throws Exception { return Optional.empty(); }
    default Recall missingAfterScan(Binding binding) throws Exception { return Recall.CONFLICT; }
    List<Binding> entryBindings(ServerPlayer player) throws Exception;
    Optional<Binding> inspect(Entity entity) throws Exception;
    boolean matches(Binding binding, Entity entity) throws Exception;
    /** Persistent assets require owner-file confirmation; pure temporaries require a recorded native end or bounded retirement. */
    Recall recall(Binding binding) throws Exception;
    Optional<BlockPos> recoveryPosition(Binding binding) throws Exception;
}
