package cn.saodg.application;

import cn.saodg.api.CompanionPort;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.util.*;

/** Native companions remain assets of their original owner. No lease is a cleanup/discard permit. */
public final class CompanionService implements AutoCloseable {
    private static final TicketType<UUID> TICKET = TicketType.create("saodg_companion", UUID::compareTo);
    private final MinecraftServer server;
    private final InstanceService instances;
    private final CompanionPort port;
    private record RecoveryTicket(ServerLevel level, ChunkPos chunk) {}
    private final Map<UUID, RecoveryTicket> tickets = new HashMap<>();
    private final Map<UUID, Long> retryAfter = new HashMap<>();
    private final Map<UUID, Recovery> recoveries = new HashMap<>();
    private long recoveryTick = -1;
    private int primedThisTick;
    private static final class Recovery {
        final List<ChunkPos> chunks; int cursor; long requested;
        Recovery(List<ChunkPos> chunks) { this.chunks = List.copyOf(chunks); }
    }
    private final Set<String> warned = new HashSet<>();
    public CompanionService(MinecraftServer server, InstanceService instances, CompanionPort port) { this.server = server; this.instances = instances; this.port = port; }
    public Map<String, String> health() { var values = new LinkedHashMap<>(port.diagnostics()); values.put("tickets", Integer.toString(tickets.size())); return Map.copyOf(values); }
    public int pendingFor(UUID player) {
        int pending = 0;
        for (var run : instances.runs()) {
            long count = run.record.companions.values().stream().filter(lease -> lease.binding.owner().equals(player)
                    && (lease.state == CompanionLease.State.RETURN_INTENT || lease.state == CompanionLease.State.CONFLICT)).count();
            if (count == 0 && run.record.id.equals(AssetGuard.owner(server, player))
                    && run.record.companions.values().stream().anyMatch(lease -> lease.binding.owner().equals(player))) { count = 1; }
            pending += (int) count;
        }
        return pending;
    }
    public void restorePending(InstanceService.RuntimeRun run) {
        for (var lease : run.record.companions.values()) {
            // Restart recovery changes the run phase before entities/chunks have been reconciled.
            boolean recoveringActive = lease.state == CompanionLease.State.ACTIVE
                    && (run.record.phase == cn.saodg.domain.run.RunPhase.RETURNING || run.record.phase == cn.saodg.domain.run.RunPhase.CLEANING);
            if (lease.state != CompanionLease.State.RETURN_INTENT && lease.state != CompanionLease.State.CONFLICT && !recoveringActive) { continue; }
            UUID owner = AssetGuard.owner(server, lease.binding.owner());
            if (AssetGuard.writing(server, lease.binding.owner())) { continue; }
            if (owner == null || owner.equals(run.record.id)) { AssetGuard.lock(server, lease.binding.owner(), run.record.id); }
        }
    }
    public void requestReturn(InstanceService.RuntimeRun run, UUID owner) throws IOException {
        for (var lease : run.record.companions.values()) {
            if (lease.binding.owner().equals(owner) && lease.state == CompanionLease.State.ACTIVE) { lease.state = CompanionLease.State.RETURN_INTENT; }
        }
        instances.checkpoint(); restorePending(run);
    }
    public void prepareEntry(InstanceService.RuntimeRun run, List<ServerPlayer> players) throws IOException {
        boolean changed = false;
        try {
            for (ServerPlayer player : players) {
                for (var binding : port.entryBindings(player)) { changed |= add(run, binding, CompanionLease.Purpose.PRE_ENTRY, player.blockPosition(), -1); }
            }
            if (changed) { instances.checkpoint(); }
            for (CompanionLease lease : new ArrayList<>(run.record.companions.values())) {
                if (lease.purpose == CompanionLease.Purpose.PRE_ENTRY && lease.state != CompanionLease.State.CONFIRMED && !recall(run, lease)) {
                    throw new IOException("saodg.companion.return_pending");
                }
            }
        } catch (IOException error) { throw error; }
        catch (Exception error) { throw new IOException("saodg.companion.adapter_unavailable", error); }
    }
    private boolean add(InstanceService.RuntimeRun run, CompanionPort.Binding binding, CompanionLease.Purpose purpose, BlockPos position, int room) {
        if (!run.record.members.contains(binding.owner()) || !port.supports(binding.port())) { throw new IllegalArgumentException("invalid companion owner"); }
        for (var existing : run.record.companions.values()) {
            if (existing.state != CompanionLease.State.CONFIRMED && existing.binding.entity().equals(binding.entity())) {
                if (!existing.binding.equals(binding)) { throw new IllegalStateException("saodg.companion.conflict"); } return false;
            }
        }
        if (run.record.companions.size() >= 128) { throw new IllegalStateException("saodg.companion.capacity"); }
        var lease = new CompanionLease(UUID.randomUUID(), binding, purpose, CompanionLease.State.ACTIVE, position, room);
        run.record.companions.put(lease.id, lease); return true;
    }
    public boolean canAcceptBirth(UUID owner) {
        var run = instances.runForPlayer(owner); var player = server.getPlayerList().getPlayer(owner);
        return run != null && run.layout != null && player != null && instances.inWorld(run, player) && instances.healthy()
                && run.record.phase.isCombatTimed() && !run.record.eliminated.contains(owner) && instances.inside(run, player.blockPosition())
                && instances.canAct(owner) && instances.encounters().legalPosition(run, player) && port.available() && run.record.companions.size() < 128
                && run.record.companions.values().stream().filter(lease -> lease.state == CompanionLease.State.ACTIVE && lease.purpose == CompanionLease.Purpose.INSTANCE
                && lease.binding.owner().equals(owner)).count() < 4;
    }
    public void nativeBorn(Entity entity, ServerPlayer owner, long duration) throws Exception {
        if (!server.isSameThread() || entity.level() != owner.level()
                || server.getPlayerList().getPlayer(owner.getUUID()) != owner || !canAcceptBirth(owner.getUUID())) { return; }
        var run = instances.runForPlayer(owner.getUUID()); var binding = port.born(entity, owner, duration);
        if (binding.isEmpty() || !binding.get().owner().equals(owner.getUUID())) { return; }
        var from = instances.encounters().roomAt(run, owner.blockPosition()); var to = instances.encounters().roomAt(run, entity.blockPosition());
        boolean safe = from != null && to != null && instances.inside(run, entity.blockPosition()) && owner.distanceToSqr(entity) <= 64
                && instances.encounters().canMoveBetween(run, from.index(), to.index()) && instances.level(run).noCollision(entity);
        add(run, binding.get(), CompanionLease.Purpose.INSTANCE, safe ? entity.blockPosition() : owner.blockPosition(), safe ? to.index() : from == null ? -1 : from.index());
        instances.checkpoint();
        if (!safe) {
            var lease = run.record.companions.values().stream().filter(value -> value.binding.equals(binding.get())).findFirst().orElseThrow();
            recall(run, lease);
        }
    }
    public boolean allowNativeEnd(Entity entity) {
        try { return port.allowNativeEnd(entity); }
        catch (Exception error) {
            if (warned.add("native-end:" + entity.getUUID())) { Saodg.LOGGER.warn("SAODG native companion end deferred", error); } return false;
        }
    }
    public void nativeEnded(Entity entity) throws Exception {
        var binding = port.observedEnd(entity); if (binding.isEmpty()) { return; }
        boolean changed = false;
        for (var run : instances.runs()) {
            for (var lease : run.record.companions.values()) {
                if (lease.binding.equals(binding.get())) { lease.nativeEndObserved = true; changed = true; }
            }
        }
        if (changed) { instances.checkpoint(); }
    }
    /** Called on the server join event and during bounded reconciliation of the actual instance volume. */
    public void joined(Entity entity) throws Exception {
        if (!(entity.level() instanceof ServerLevel world) || world.getServer() != server || !InstanceServiceDimension.isDungeon(world.dimension()) || entity instanceof ServerPlayer || !instances.healthy()) { return; }
        var binding = port.inspect(entity); if (binding.isEmpty()) { return; }
        var owner = server.getPlayerList().getPlayer(binding.get().owner());
        var run = instances.runForPlayer(binding.get().owner());
        if (run == null) {
            run = instances.runs().stream().filter(candidate -> candidate.record.companions.values().stream()
                    .anyMatch(old -> port.sameAsset(old.binding, binding.get()))).findFirst().orElse(null);
        }
        if (!instances.inWorld(run, entity) || !instances.inside(run, entity.blockPosition())) { return; }
        boolean recovering = !run.record.phase.isCombatTimed() || run.record.eliminated.contains(binding.get().owner());
        if (recovering) {
            if (run.record.companions.values().stream().noneMatch(old -> port.sameAsset(old.binding, binding.get()))) { return; }
        } else if (owner == null || owner.level() != instances.level(run) || run.layout == null || !instances.inside(run, owner.blockPosition())) { return; }
        var room = run.layout == null ? null : instances.encounters().roomAt(run, entity.blockPosition());
        if (!recovering && room == null) { return; }
        if (add(run, binding.get(), CompanionLease.Purpose.INSTANCE, entity.blockPosition(), room == null ? -1 : room.index())) {
            long active = run.record.companions.values().stream().filter(lease -> lease.state == CompanionLease.State.ACTIVE
                    && lease.purpose == CompanionLease.Purpose.INSTANCE && lease.binding.owner().equals(binding.get().owner())).count();
            var ownerRoom = owner == null || run.layout == null ? null : instances.encounters().roomAt(run, owner.blockPosition());
            boolean legalOrigin = recovering || owner != null && ownerRoom != null && room != null && instances.encounters().legalPosition(run, owner)
                    && instances.encounters().canMoveBetween(run, ownerRoom.index(), room.index());
            if (!recovering && (active > 4 || !legalOrigin)) {
                run.record.companions.values().stream().filter(lease -> lease.binding.equals(binding.get())).forEach(lease -> lease.state = CompanionLease.State.RETURN_INTENT);
            }
            instances.checkpoint();
        }
    }
    /** Compatibility suppression only. A past journal entry never restores live combat permission. */
    public boolean tracked(Entity entity) {
        if (entity == null) { return false; }
        String type = String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()));
        return instances.runs().stream().flatMap(run -> run.record.companions.values().stream()).anyMatch(lease -> lease.purpose == CompanionLease.Purpose.INSTANCE
                && lease.binding.entity().equals(entity.getUUID()) && lease.binding.entityType().equals(type));
    }
    public UUID runId(Entity entity) {
        if (!currentBody(entity)) { return null; }
        for (var run : instances.runs()) {
            if (!instances.inWorld(run, entity) || !run.record.phase.isCombatTimed()) { continue; }
            for (var lease : run.record.companions.values()) {
                if (lease.state != CompanionLease.State.ACTIVE || lease.purpose != CompanionLease.Purpose.INSTANCE || !lease.binding.entity().equals(entity.getUUID())
                        || run.record.eliminated.contains(lease.binding.owner())) { continue; }
                try { return port.matches(lease.binding, entity) ? run.record.id : null; }
                catch (Exception error) { warn(run, error); return null; }
            }
        }
        return null;
    }
    public UUID playerOwner(Entity entity) {
        UUID id = runId(entity); var run = instances.run(id); if (run == null) { return null; }
        return run.record.companions.values().stream().filter(lease -> lease.state == CompanionLease.State.ACTIVE && lease.binding.entity().equals(entity.getUUID()))
                .map(lease -> lease.binding.owner()).findFirst().orElse(null);
    }
    public boolean legalPosition(InstanceService.RuntimeRun run, Entity entity, int actualRoom) {
        return instances.inWorld(run, entity) && currentBody(entity) && run.record.companions.values().stream().anyMatch(lease -> lease.state == CompanionLease.State.ACTIVE && lease.purpose == CompanionLease.Purpose.INSTANCE
                && lease.binding.entity().equals(entity.getUUID()) && lease.room >= 0 && instances.encounters().canMoveBetween(run, lease.room, actualRoom));
    }
    /** A matching native deployment proves ownership, while the live index proves which body may act. */
    private boolean currentBody(Entity entity) {
        return entity != null && server.isSameThread() && !entity.isRemoved() && entity.level() instanceof ServerLevel world
                && world.getServer() == server && InstanceServiceDimension.isDungeon(world.dimension()) && world.getEntity(entity.getUUID()) == entity;
    }
    public void tick(InstanceService.RuntimeRun run) {
        if (instances.level(run) == null || !instances.healthy() || server.getTickCount() % 5 != 0) { return; }
        try {
            if (run.record.phase.isCombatTimed() && run.layout != null || run.record.phase == cn.saodg.domain.run.RunPhase.RETURNING
                    || run.record.phase == cn.saodg.domain.run.RunPhase.CLEANING) {
                // At most one bounded sweep per run/second; join metadata may be finalized after Forge's join event.
                if (server.getTickCount() % 20 == 0) {
                    Set<UUID> scanned = new HashSet<>();
                    for (var region : run.record.regions) {
                        int x = run.record.slot * 1024 + region.cell().x() * region.stride(), z = region.cell().z() * region.stride();
                        for (Entity entity : instances.level(run).getEntities((Entity) null, new net.minecraft.world.phys.AABB(x, region.baseY(), z, x + region.stride(), Math.max(112, region.baseY() + region.height()), z + region.stride()))) {
                            if (!scanned.add(entity.getUUID())) { continue; }
                            if (scanned.size() > 512) { throw new IOException("saodg.companion.scan_capacity"); }
                            joined(entity);
                        }
                    }
                }
            }
            for (CompanionLease lease : new ArrayList<>(run.record.companions.values())) {
                if (lease.state == CompanionLease.State.CONFIRMED || lease.state == CompanionLease.State.CONFLICT) { continue; }
                Entity entity = instances.level(run).getEntity(lease.binding.entity());
                ServerPlayer owner = server.getPlayerList().getPlayer(lease.binding.owner());
                boolean returning = !run.record.phase.isCombatTimed() || run.record.eliminated.contains(lease.binding.owner()) || owner == null || owner.level() != instances.level(run);
                if (returning || lease.state == CompanionLease.State.RETURN_INTENT || entity == null || entity.isRemoved() || !port.matches(lease.binding, entity)) {
                    if (server.getTickCount() >= retryAfter.getOrDefault(lease.id, 0L)) { recall(run, lease); }
                    continue;
                }
                if (entity instanceof Mob mob && (!instances.canAct(lease.binding.owner()) || mob.getTarget() != null && !run.record.id.equals(instances.ownerOf(mob.getTarget())))) { mob.setTarget(null); }
                var room = instances.encounters().roomAt(run, entity.blockPosition());
                if (!instances.inside(run, entity.blockPosition()) || room == null
                        || entity.getY() < run.snapshot.rooms().get(room.definitionId()).baseY() + 1
                        || entity.getY() >= run.snapshot.rooms().get(room.definitionId()).baseY() + run.snapshot.rooms().get(room.definitionId()).height()
                        || room.index() != lease.room && !instances.encounters().canMoveBetween(run, lease.room, room.index())) {
                    if (!move(run, lease, entity, lease.room)) { recall(run, lease); }
                } else { lease.room = room.index(); lease.position = entity.blockPosition().immutable(); }
            }
        } catch (Exception error) {
            warn(run, error);
            if (run.record.phase.isCombatTimed()) {
                try { instances.abort(run.record.id, "companion_operation_unconfirmed"); }
                catch (IOException secondary) { warn(run, secondary); }
            }
        }
    }
    private boolean recall(InstanceService.RuntimeRun run, CompanionLease lease) throws Exception {
        retryAfter.put(lease.id, (long) server.getTickCount() + 20);
        UUID lock = AssetGuard.owner(server, lease.binding.owner());
        if (AssetGuard.writing(server, lease.binding.owner())) { return false; }
        if (lock != null && !lock.equals(run.record.id)) { return false; }
        if (lease.state != CompanionLease.State.RETURN_INTENT) { lease.state = CompanionLease.State.RETURN_INTENT; instances.checkpoint(); }
        AssetGuard.lock(server, lease.binding.owner(), run.record.id);
        var result = port.recall(lease.binding);
        if (result == CompanionPort.Recall.CONFIRMED) { return acknowledge(run, lease); }
        if (result == CompanionPort.Recall.CONFLICT) {
            lease.state = CompanionLease.State.CONFLICT; instances.checkpoint(); release(lease.id); recoveries.remove(lease.id);
            warn(run, new IOException("saodg.companion.conflict")); return false;
        }
        if (lease.purpose == CompanionLease.Purpose.INSTANCE) {
            var scanned = recover(run, lease);
            if (scanned == CompanionPort.Recall.CONFIRMED) { return acknowledge(run, lease); }
            if (scanned == CompanionPort.Recall.CONFLICT) {
                lease.state = CompanionLease.State.CONFLICT; instances.checkpoint(); release(lease.id); recoveries.remove(lease.id);
                warn(run, new IOException("saodg.companion.deployment_unavailable"));
            }
        }
        return false;
    }
    private boolean acknowledge(InstanceService.RuntimeRun run, CompanionLease lease) throws IOException {
        lease.state = CompanionLease.State.CONFIRMED; instances.checkpoint(); release(lease.id); recoveries.remove(lease.id);
        if (run.record.companions.values().stream().noneMatch(other -> other.binding.owner().equals(lease.binding.owner())
                && (other.state == CompanionLease.State.RETURN_INTENT || other.state == CompanionLease.State.CONFLICT))) {
            AssetGuard.unlock(server, lease.binding.owner(), run.record.id);
        }
        return true;
    }
    private CompanionPort.Recall recover(InstanceService.RuntimeRun run, CompanionLease lease) throws Exception {
        Recovery recovery = recoveries.get(lease.id);
        if (recovery == null) {
            LinkedHashSet<ChunkPos> chunks = new LinkedHashSet<>();
            if (instances.inside(run, lease.position)) { chunks.add(new ChunkPos(lease.position)); }
            var nativePosition = port.recoveryPosition(lease.binding);
            if (nativePosition.isPresent() && instances.inside(run, nativePosition.get())) { chunks.add(new ChunkPos(nativePosition.get())); }
            for (var region : run.record.regions) {
                int x = run.record.slot * 1024 + region.cell().x() * region.stride(), z = region.cell().z() * region.stride();
                for (int cx = x >> 4; cx <= (x + region.stride() - 1) >> 4; cx++) { for (int cz = z >> 4; cz <= (z + region.stride() - 1) >> 4; cz++) { chunks.add(new ChunkPos(cx, cz)); } }
            }
            recovery = new Recovery(new ArrayList<>(chunks)); recoveries.put(lease.id, recovery);
        }
        RecoveryTicket current = tickets.get(lease.id);
        if (current != null) {
            if (!current.level().areEntitiesLoaded(current.chunk().toLong()) || server.getTickCount() - recovery.requested < 2) { return CompanionPort.Recall.WAITING; }
            release(lease.id); recovery.cursor++;
        }
        if (recovery.cursor >= recovery.chunks.size()) { return port.missingAfterScan(lease.binding); }
        if (recoveryTick != server.getTickCount()) { recoveryTick = server.getTickCount(); primedThisTick = 0; }
        if (tickets.size() >= 16 || primedThisTick >= 2) { return CompanionPort.Recall.WAITING; }
        ChunkPos next = recovery.chunks.get(recovery.cursor);
        ServerLevel world = instances.level(run);
        tickets.put(lease.id, new RecoveryTicket(world, next)); recovery.requested = server.getTickCount(); primedThisTick++;
        world.getChunkSource().addRegionTicket(TICKET, next, 2, lease.id, true); world.getChunk(next.x, next.z);
        return CompanionPort.Recall.WAITING;
    }
    public boolean settled(InstanceService.RuntimeRun run) { return run.record.companions.values().stream().allMatch(lease -> lease.state == CompanionLease.State.CONFIRMED); }
    public void retry(InstanceService.RuntimeRun run) throws IOException {
        for (var lease : run.record.companions.values()) { if (lease.state == CompanionLease.State.CONFLICT) { lease.state = CompanionLease.State.RETURN_INTENT; } retryAfter.remove(lease.id); release(lease.id); recoveries.remove(lease.id); }
        instances.checkpoint();
    }
    public void followTeleport(InstanceService.RuntimeRun run, ServerPlayer owner, int room) throws IOException {
        for (var lease : new ArrayList<>(run.record.companions.values())) {
            if (lease.purpose != CompanionLease.Purpose.INSTANCE || lease.state != CompanionLease.State.ACTIVE || !lease.binding.owner().equals(owner.getUUID())) { continue; }
            Entity entity = instances.level(run).getEntity(lease.binding.entity());
            try { if (entity != null && port.matches(lease.binding, entity) && !move(run, lease, entity, room)) { recall(run, lease); } }
            catch (Exception error) { throw new IOException("saodg.companion.return_pending", error); }
        }
    }
    private boolean move(InstanceService.RuntimeRun run, CompanionLease lease, Entity entity, int room) {
        if (run.layout == null || room < 0 || room >= run.layout.rooms().size() || entity.isPassenger() || entity.isVehicle()) { return false; }
        var placed = run.layout.rooms().get(room); var definition = run.snapshot.rooms().get(placed.definitionId());
        BlockPos position = StructurePlacer.world(run.record.slot, placed, definition, definition.arrival());
        var destination = new net.minecraft.world.phys.Vec3(position.getX() + .5, position.getY(), position.getZ() + .5);
        if (!ReturnLocation.safe(instances.level(run), destination.x, destination.y, destination.z)
                || !instances.level(run).noCollision(entity, entity.getBoundingBox().move(destination.subtract(entity.position())))) { return false; }
        entity.moveTo(destination.x, destination.y, destination.z, entity.getYRot(), entity.getXRot());
        entity.fallDistance = 0; lease.position = position; lease.room = room; return true;
    }
    private void warn(InstanceService.RuntimeRun run, Exception error) {
        String key = run.record.id + ":" + error.getMessage(); if (warned.add(key)) { Saodg.LOGGER.warn("SAODG companion operation pending for {}", run.record.id, error); }
    }
    private void release(UUID lease) {
        RecoveryTicket ticket = tickets.remove(lease);
        if (ticket != null) { ticket.level().getChunkSource().removeRegionTicket(TICKET, ticket.chunk(), 2, lease, true); }
    }
    public void closed(InstanceService.RuntimeRun run) {
        run.record.companions.keySet().forEach(this::release); run.record.companions.keySet().forEach(retryAfter::remove); run.record.companions.keySet().forEach(recoveries::remove);
        run.record.companions.values().forEach(lease -> warned.remove("native-end:" + lease.binding.entity())); warned.removeIf(key -> key.startsWith(run.record.id.toString()));
    }
    @Override public void close() { for (UUID lease : new ArrayList<>(tickets.keySet())) { release(lease); } }
}
