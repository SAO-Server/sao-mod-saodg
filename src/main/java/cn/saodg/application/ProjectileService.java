package cn.saodg.application;

import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.ProjectileLease;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.*;

/** Observed provenance, physical path checks and conservative separation of recoverable assets from temporary effects. */
public final class ProjectileService {
    public static final int HISTORY_LIMIT = 16384;
    public static final int ACTIVE_LIMIT = 256;
    private final MinecraftServer server;
    private final InstanceService instances;
    private record Birth(WeakReference<Projectile> object, UUID run, UUID parent, UUID player, Vec3 origin, int room, long observed,
                         cn.saodg.platform.forge.ProjectileDebits.Stamp debit) {}
    private final Map<UUID, Birth> births = new HashMap<>();
    private final Map<UUID, WeakReference<Projectile>> objects = new HashMap<>();
    private long escrowTick = -1;
    private int escrowedThisTick;
    private final Map<UUID, Long> nextEscrowAttempt = new HashMap<>();
    public ProjectileService(MinecraftServer server, InstanceService instances) { this.server = server; this.instances = instances; }
    private static boolean known(Projectile projectile) {
        return projectile.getClass() == Arrow.class || projectile.getClass() == SpectralArrow.class || projectile.getClass() == ThrownTrident.class || projectile.getClass() == Snowball.class
                || cn.saodg.integration.tacz.TaczHooks.known(projectile) || cn.saodg.integration.NativeEncounterEntities.missile(projectile);
    }
    private static String type(Entity entity) { return String.valueOf(ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())); }
    public static String capabilityHash(Entity entity) { return caps(entity); }
    private static String caps(Entity entity) {
        var nbt = entity.saveWithoutId(new CompoundTag());
        if (nbt.contains("ForgeCaps") && !nbt.contains("ForgeCaps", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.projectile.asset_changed"); }
        return RewardPayload.sha256(RewardCodec.canonical(nbt.getCompound("ForgeCaps")));
    }
    public static boolean emptyInventory(Entity entity) {
        if (entity.isPassenger() || entity.isVehicle()) { return false; }
        boolean[] empty = {true}; entity.getCapability(ForgeCapabilities.ITEM_HANDLER).ifPresent(handler -> {
            if (handler.getSlots() > 64) { empty[0] = false; return; }
            for (int slot = 0; slot < handler.getSlots(); slot++) { if (!handler.getStackInSlot(slot).isEmpty()) { empty[0] = false; break; } }
        }); return empty[0];
    }
    private static boolean disposable(Projectile projectile) {
        if (!known(projectile) || !emptyInventory(projectile) || projectile instanceof ThrownTrident) { return false; }
        return projectile instanceof AbstractArrow arrow ? arrow.pickup != AbstractArrow.Pickup.ALLOWED : projectile.getClass() == Snowball.class || cn.saodg.integration.tacz.TaczHooks.known(projectile) || cn.saodg.integration.NativeEncounterEntities.missile(projectile);
    }
    private InstanceService.RuntimeRun run(UUID projectile) {
        return instances.runs().stream().filter(candidate -> candidate.record.projectiles.containsKey(projectile)).findFirst().orElse(null);
    }
    public boolean tracked(Entity entity) {
        if (!(entity instanceof Projectile)) { return false; } var run = run(entity.getUUID());
        return run != null && run.record.projectiles.get(entity.getUUID()).entityType.equals(type(entity));
    }
    public int heldFor(UUID player) {
        return (int) instances.runs().stream().filter(run -> instances.level(run) != null).flatMap(run -> run.record.projectiles.values().stream()
                .filter(lease -> player.equals(lease.player) && lease.state == ProjectileLease.State.HELD)
                .map(lease -> instances.level(run).getEntity(lease.id))).filter(Objects::nonNull).filter(entity -> !entity.isRemoved()).count();
    }
    private boolean identity(Projectile projectile, InstanceService.RuntimeRun run, ProjectileLease lease) {
        var object = objects.get(projectile.getUUID());
        return object != null && object.get() == projectile && savedIdentity(projectile, run, lease);
    }
    private boolean savedIdentity(Projectile projectile, InstanceService.RuntimeRun run, ProjectileLease lease) {
        var data = projectile.getPersistentData().getCompound("saodg"); var parent = projectile.getOwner();
        return known(projectile) && projectile.level() instanceof ServerLevel world && world.getServer() == server && instances.inWorld(run, projectile) && lease.entityType.equals(type(projectile))
                && data.hasUUID("projectile_nonce") && data.getUUID("projectile_nonce").equals(lease.nonce) && data.hasUUID("run_id") && data.getUUID("run_id").equals(run.record.id)
                && (parent == null || parent.getUUID().equals(lease.parent));
    }
    public void ownerAssigned(Projectile projectile, Entity parent) {
        if (!server.isSameThread() || !(projectile.level() instanceof ServerLevel world) || world.getServer() != server || !InstanceServiceDimension.isDungeon(world.dimension()) || projectile.tickCount != 0 || !known(projectile)
                || parent == null || parent == projectile || parent.level() != world || world.getEntity(projectile.getUUID()) != null || tracked(projectile)) { return; }
        var run = instances.run(instances.ownerOf(parent));
        Boolean factory = SkillAreaPolicy.projectileBirthPermission(parent);
        if (run == null || run.layout == null || !instances.healthy() || !run.record.phase.isCombatTimed() || (factory == null ? !instances.effectAllowed(parent) : !factory)
                || !instances.encounters().legalPosition(run, parent)) { return; }
        var room = instances.encounters().roomAt(run, parent.blockPosition()); if (room == null) { return; }
        long now = world.getGameTime(); births.entrySet().removeIf(value -> value.getValue().object().get() == null || now - value.getValue().observed() > 40);
        if (births.size() >= 512) { return; }
        cn.saodg.platform.forge.ProjectileDebits.Stamp debit;
        if (parent instanceof ServerPlayer player) { debit = cn.saodg.platform.forge.ProjectileDebits.current(player, run.record.id); }
        else if (parent instanceof Projectile && run.record.projectiles.containsKey(parent.getUUID())) {
            var previous = run.record.projectiles.get(parent.getUUID()); debit = new cn.saodg.platform.forge.ProjectileDebits.Stamp(previous.debitGroup, previous.debitSequence, previous.serverGift);
        } else { debit = new cn.saodg.platform.forge.ProjectileDebits.Stamp(null, 0, true); }
        births.put(projectile.getUUID(), new Birth(new WeakReference<>(projectile), run.record.id, parent.getUUID(), instances.contributingPlayer(parent), parent.position(), room.index(), now, debit));
    }
    private boolean live(Projectile projectile, InstanceService.RuntimeRun run, ProjectileLease lease) {
        return run != null && instances.healthy() && run.record.phase.isCombatTimed() && lease.state == ProjectileLease.State.ACTIVE
                && (run.record.phase != cn.saodg.domain.run.RunPhase.BOSS_ACTIVE || run.layout != null && lease.room < run.layout.rooms().size()
                && run.layout.rooms().get(lease.room).kind() == cn.saodg.domain.layout.Layout.Kind.BOSS)
                && (instances.itemReturns() == null || instances.itemReturns().origin(projectile.getUUID()) == null)
                && instances.inWorld(run, projectile) && !projectile.isRemoved() && identity(projectile, run, lease)
                && projectile.level().getGameTime() < lease.expires && emptyInventory(projectile) && lease.capabilities.equals(caps(projectile));
    }
    public UUID runId(Entity entity) {
        if (!(entity instanceof Projectile projectile)) { return null; }
        var run = run(entity.getUUID()); if (run == null) { return null; } var lease = run.record.projectiles.get(entity.getUUID());
        return live(projectile, run, lease) ? run.record.id : null;
    }
    public UUID playerOwner(Entity entity) {
        UUID id = runId(entity); var run = instances.run(id); return run == null ? null : run.record.projectiles.get(entity.getUUID()).player;
    }
    public boolean mayFire(ServerPlayer player, int reserve) {
        var run = instances.runForPlayer(player.getUUID());
        return run != null && instances.healthy() && instances.itemReturnsAvailable() && instances.itemReturns().hasCapacity(ACTIVE_LIMIT * 2)
                && run.record.phase.isCombatTimed() && !run.record.eliminated.contains(player.getUUID()) && instances.canAct(player.getUUID())
                && run.record.projectiles.size() + reserve <= HISTORY_LIMIT
                && instances.encounters().legalPosition(run, player) && activeCount(run) + reserve <= ACTIVE_LIMIT;
    }
    public boolean mayEmit(ServerPlayer player, int reserve) {
        var run = instances.runForPlayer(player.getUUID());
        return Boolean.TRUE.equals(SkillAreaPolicy.projectileBirthPermission(player)) && run != null && instances.healthy()
                && instances.itemReturnsAvailable() && instances.itemReturns().hasCapacity(ACTIVE_LIMIT * 2) && run.record.phase.isCombatTimed()
                && run.record.projectiles.size() + reserve <= HISTORY_LIMIT && activeCount(run) + reserve <= ACTIVE_LIMIT;
    }
    private long activeCount(InstanceService.RuntimeRun run) {
        return run.record.projectiles.values().stream().filter(lease -> lease.state != ProjectileLease.State.RETIRED)
                .map(lease -> instances.level(run).getEntity(lease.id)).filter(Objects::nonNull).filter(entity -> !entity.isRemoved()).count();
    }
    public void joined(Projectile projectile, boolean loadedFromDisk) throws IOException {
        if (!server.isSameThread() || !(projectile.level() instanceof ServerLevel world) || world.getServer() != server || !InstanceServiceDimension.isDungeon(world.dimension())) { return; }
        var existing = run(projectile.getUUID());
        if (existing != null) {
            // A loaded object may rebind to its journal. A new /summon object cannot take over the same UUID/nonce.
            if (loadedFromDisk && savedIdentity(projectile, existing, existing.record.projectiles.get(projectile.getUUID()))) { objects.put(projectile.getUUID(), new WeakReference<>(projectile)); }
            return;
        }
        if (loadedFromDisk || projectile.tickCount != 0 || !known(projectile) || !emptyInventory(projectile) || !instances.healthy()) { return; }
        Birth birth = births.remove(projectile.getUUID());
        if (birth == null || birth.object().get() != projectile || projectile.level().getGameTime() - birth.observed() > 40) { return; }
        var run = instances.run(birth.run());
        if (!instances.inWorld(run, projectile) || run.layout == null || !run.record.phase.isCombatTimed() || !instances.inside(run, projectile.blockPosition())) { return; }
        Entity parent = projectile.getOwner(); if (parent != null && !parent.getUUID().equals(birth.parent())) { return; }
        int depth = 0; UUID ancestor = birth.parent();
        while (run.record.projectiles.containsKey(ancestor)) { if (++depth >= 8) { throw new IOException("saodg.projectile.parent_chain"); } ancestor = run.record.projectiles.get(ancestor).parent; }
        if (run.record.projectiles.size() >= HISTORY_LIMIT || activeCount(run) >= ACTIVE_LIMIT) {
            throw new IOException("saodg.projectile.capacity");
        }
        var root = projectile.getPersistentData();
        if (root.contains("saodg") && !root.contains("saodg", Tag.TAG_COMPOUND)) { throw new IOException("saodg.projectile.asset_changed"); }
        var marker = root.getCompound("saodg").copy(); if (marker.contains("projectile_nonce")) { return; }
        UUID nonce = UUID.randomUUID(); long now = projectile.level().getGameTime();
        var lease = new ProjectileLease(projectile.getUUID(), birth.parent(), birth.player(), nonce, type(projectile), caps(projectile), disposable(projectile),
                now, Math.addExact(now, 6000), birth.room(), birth.origin());
        lease.debitGroup = birth.debit().group(); lease.debitSequence = birth.debit().sequence(); lease.serverGift = birth.debit().gift();
        if (projectile instanceof AbstractArrow arrow) { lease.initialItemHash = cn.saodg.platform.forge.ProjectileItems.hash(cn.saodg.platform.forge.ProjectileItems.payload(arrow)); }
        marker.putUUID("projectile_nonce", nonce); marker.putUUID("run_id", run.record.id); marker.putString("role", "projectile"); root.put("saodg", marker);
        run.record.projectiles.put(lease.id, lease); objects.put(lease.id, new WeakReference<>(projectile)); instances.checkpoint();
        if (projectile instanceof AbstractArrow arrow && arrow.pickup == AbstractArrow.Pickup.ALLOWED) { cn.saodg.platform.forge.ProjectileDebits.enlist(lease); }
    }
    private boolean path(InstanceService.RuntimeRun run, ProjectileLease lease, Vec3 to) {
        return path(run, lease.position, lease.room, to);
    }
    private boolean path(InstanceService.RuntimeRun run, Vec3 from, int previous, Vec3 to) {
        if (!Double.isFinite(to.x) || !Double.isFinite(to.y) || !Double.isFinite(to.z) || from.distanceToSqr(to) > 256 * 256) { return false; }
        int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to)));
        for (int step = 0; step <= steps; step++) {
            var point = from.lerp(to, step / (double) steps); var pos = BlockPos.containing(point);
            if (!instances.inside(run, pos)) { return false; }
            var room = instances.encounters().roomAt(run, pos);
            if (room == null || room.index() != previous && !instances.encounters().canMoveBetween(run, previous, room.index())) { return false; }
            previous = room.index();
        }
        return true;
    }
    public boolean canAffectAt(Projectile projectile, Entity target, Vec3 center) {
        var run = run(projectile.getUUID()); if (run == null || target == null) { return false; }
        var lease = run.record.projectiles.get(projectile.getUUID());
        if (!live(projectile, run, lease) || target.level() != projectile.level() || !target.isAlive() || !run.record.id.equals(instances.ownerOf(target))
                || !instances.encounters().legalPosition(run, target) || lease.player != null && instances.contributingPlayer(target) != null
                || !path(run, lease, projectile.position()) || !path(run, lease, center)) { return false; }
        var room = instances.encounters().roomAt(run, BlockPos.containing(center));
        return room != null && path(run, center, room.index(), target.position());
    }
    public boolean canImpact(Projectile projectile, HitResult hit) {
        var run = run(projectile.getUUID()); if (run == null) { return false; } var lease = run.record.projectiles.get(projectile.getUUID());
        return live(projectile, run, lease) && path(run, lease, hit.getLocation());
    }
    public boolean legalPosition(InstanceService.RuntimeRun run, Projectile projectile) {
        var lease = run.record.projectiles.get(projectile.getUUID()); return lease != null && live(projectile, run, lease) && path(run, lease, projectile.position());
    }
    public boolean canHit(Projectile projectile, Entity target) {
        var run = run(projectile.getUUID()); if (run == null) { return false; } var lease = run.record.projectiles.get(projectile.getUUID());
        if (!live(projectile, run, lease) || !run.record.id.equals(instances.ownerOf(target)) || !path(run, lease, projectile.position())
                || !instances.encounters().legalPosition(run, target)) { return false; }
        if (lease.player != null && instances.contributingPlayer(target) != null) { return false; }
        var from = instances.encounters().roomAt(run, projectile.blockPosition()); var to = instances.encounters().roomAt(run, target.blockPosition());
        return from != null && to != null && instances.encounters().canMoveBetween(run, from.index(), to.index());
    }
    public boolean scoped(Projectile projectile) {
        return InstanceServiceDimension.isDungeon(projectile.level().dimension()) || tracked(projectile)
                || projectile.getOwner() != null && instances.ownerOf(projectile.getOwner()) != null;
    }
    public boolean canPickUp(AbstractArrow arrow, ServerPlayer player) {
        if (!scoped(arrow)) { return true; }
        var run = run(arrow.getUUID()); if (run == null || !instances.healthy() || !run.record.id.equals(instances.ownerOf(player))) { return false; }
        var lease = run.record.projectiles.get(arrow.getUUID());
        var from = instances.encounters().roomAt(run, arrow.blockPosition()); var to = instances.encounters().roomAt(run, player.blockPosition());
        return arrow.pickup != AbstractArrow.Pickup.DISALLOWED && lease.player != null && identity(arrow, run, lease) && emptyInventory(arrow) && !cn.saodg.platform.forge.AssetGuard.frozen(player)
                && (!(arrow instanceof ThrownTrident) || lease.player.equals(player.getUUID()))
                && player.distanceToSqr(arrow) <= 9 && from != null && to != null && instances.encounters().canMoveBetween(run, from.index(), to.index())
                && instances.encounters().legalPosition(run, player) && path(run, lease, arrow.position()) && lease.capabilities.equals(caps(arrow));
    }
    public boolean capture(AbstractArrow arrow, UUID recipient) throws IOException {
        var run = run(arrow.getUUID()); if (run == null || !instances.itemReturnsAvailable()) { return false; }
        var lease = run.record.projectiles.get(arrow.getUUID());
        if (arrow.pickup != AbstractArrow.Pickup.ALLOWED || lease.player == null || !run.record.members.contains(recipient) || !identity(arrow, run, lease)
                || !emptyInventory(arrow) || !lease.capabilities.equals(caps(arrow))) { return false; }
        if (escrowTick != server.getTickCount()) { escrowTick = server.getTickCount(); escrowedThisTick = 0; }
        if (escrowedThisTick >= 2 || nextEscrowAttempt.getOrDefault(lease.id, 0L) > server.getTickCount()) { return false; }
        escrowedThisTick++; nextEscrowAttempt.put(lease.id, (long) server.getTickCount() + 100);
        try { if (!cn.saodg.platform.forge.ProjectileDebits.proves(instances, server, run.record.id, lease)) { return false; } }
        catch (Exception error) { throw new IOException("saodg.item_return.debit_unconfirmed", error); }
        var payload = cn.saodg.platform.forge.ProjectileItems.payload(arrow);
        var proposed = new cn.saodg.infrastructure.persistence.ItemReturnRecord(lease.id, run.record.id, lease.nonce, lease.parent, lease.player, recipient,
                lease.entityType, lease.capabilities, payload, lease.initialItemHash);
        instances.itemReturns().seal(proposed);
        if (!identity(arrow, run, lease) || !emptyInventory(arrow) || !lease.capabilities.equals(caps(arrow))) { throw new IOException("saodg.item_return.conflict"); }
        // The same observed object supplied this payload, and no gameplay callback runs during the file barrier.
        arrow.discard();
        lease.state = ProjectileLease.State.RETIRED; nextEscrowAttempt.remove(lease.id); return true; // The independent origin seal is already durable before removal.
    }
    public void confirmDebits(UUID runId, UUID group, long sequence) throws IOException {
        var run = instances.run(runId); if (run == null) { return; } boolean changed = false;
        for (var lease : run.record.projectiles.values()) {
            if (group.equals(lease.debitGroup) && lease.debitSequence <= sequence && !lease.debitConfirmed) { lease.debitConfirmed = true; changed = true; }
        }
        if (changed) { instances.checkpoint(); }
    }
    public boolean readyForCleanup(InstanceService.RuntimeRun run) {
        if (instances.level(run) == null) { return false; }
        for (var lease : run.record.projectiles.values()) {
            var entity = instances.level(run).getEntity(lease.id);
            if (entity instanceof AbstractArrow arrow && !arrow.isRemoved() && arrow.pickup == AbstractArrow.Pickup.ALLOWED && lease.player != null
                    && identity(arrow, run, lease) && emptyInventory(arrow) && lease.capabilities.equals(caps(arrow))
                    && (instances.itemReturns() == null || instances.itemReturns().origin(lease.id) == null)) { return false; }
        }
        return true;
    }
    public void rejectImpact(Projectile projectile) throws IOException {
        var run = run(projectile.getUUID()); if (run == null) { return; } var lease = run.record.projectiles.get(projectile.getUUID());
        if (lease.disposable && canRemove(run, projectile)) { lease.state = ProjectileLease.State.RETIRED; instances.checkpoint(); projectile.discard(); }
        else { lease.state = ProjectileLease.State.HELD; instances.checkpoint(); freeze(projectile); }
    }
    /** Called before native arrow/trident ticking can auto-return, despawn or create an ItemEntity. */
    public boolean holdNativeTick(Projectile projectile) {
        var run = run(projectile.getUUID()); if (run == null) { return false; } var lease = run.record.projectiles.get(projectile.getUUID());
        Entity parent = projectile.getOwner();
        boolean unsafeLoyalty = projectile instanceof ThrownTrident && (parent == null || !parent.isAlive() || parent.level() != projectile.level());
        if (!unsafeLoyalty && live(projectile, run, lease) && path(run, lease, projectile.position())) { return false; }
        if (lease.disposable && canRemove(run, projectile)) { return false; }
        if (instances.healthy() && lease.state != ProjectileLease.State.HELD) {
            lease.state = ProjectileLease.State.HELD;
            try { instances.checkpoint(); } catch (IOException error) { throw new IllegalStateException("saodg.projectile.asset_changed", error); }
        }
        if (identity(projectile, run, lease)) { projectile.setPos(lease.position.x, lease.position.y, lease.position.z); }
        freeze(projectile); return true;
    }
    private static void freeze(Projectile projectile) {
        projectile.setDeltaMovement(Vec3.ZERO); projectile.setNoGravity(true); if (projectile instanceof AbstractArrow arrow && arrow.pickup == AbstractArrow.Pickup.ALLOWED) { arrow.setNoPhysics(true); }
    }
    public void tick(InstanceService.RuntimeRun run) throws IOException {
        if (instances.level(run) == null || !instances.healthy()) { return; }
        for (var lease : run.record.projectiles.values()) {
            Entity found = instances.level(run).getEntity(lease.id);
            if (!(found instanceof Projectile projectile) || projectile.isRemoved()) { continue; }
            if (projectile instanceof AbstractArrow arrow && instances.itemReturns() != null && instances.itemReturns().origin(lease.id) != null) {
                if (instances.itemReturns().suppressDuplicate(arrow)) { lease.state = ProjectileLease.State.RETIRED; continue; }
                freeze(projectile); continue;
            }
            boolean exploringLeftBehind = run.layout != null && run.record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE
                    && run.layout.rooms().get(lease.room).kind() != cn.saodg.domain.layout.Layout.Kind.BOSS;
            boolean okay = !exploringLeftBehind && live(projectile, run, lease) && path(run, lease, projectile.position());
            if (okay) { lease.position = projectile.position(); var room = instances.encounters().roomAt(run, projectile.blockPosition()); if (room != null) { lease.room = room.index(); } continue; }
            if (projectile instanceof AbstractArrow arrow && lease.player != null && capture(arrow, lease.player)) { continue; }
            if (lease.disposable && canRemove(run, projectile)) {
                if (lease.state != ProjectileLease.State.RETIRED) { lease.state = ProjectileLease.State.RETIRED; instances.checkpoint(); }
                projectile.discard();
            } else {
                if (lease.state != ProjectileLease.State.HELD) { lease.state = ProjectileLease.State.HELD; instances.checkpoint(); }
                freeze(projectile);
            }
        }
    }
    public boolean canRemove(InstanceService.RuntimeRun run, Entity entity) {
        if (!(entity instanceof Projectile projectile)) { return false; } var lease = run.record.projectiles.get(entity.getUUID());
        return lease != null && lease.disposable && identity(projectile, run, lease) && disposable(projectile) && lease.capabilities.equals(caps(projectile));
    }
    public void closed(InstanceService.RuntimeRun run) {
        run.record.projectiles.keySet().forEach(objects::remove); births.values().removeIf(birth -> birth.run().equals(run.record.id));
        run.record.projectiles.keySet().forEach(nextEscrowAttempt::remove);
        cn.saodg.platform.forge.ProjectileDebits.closed(server, run.record.id);
    }
}
