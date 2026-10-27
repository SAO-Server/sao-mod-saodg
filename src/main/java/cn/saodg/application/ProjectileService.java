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
    private record Birth(WeakReference<Projectile> object, UUID run, UUID parent, UUID player, Vec3 origin, int room, long observed) {}
    private final Map<UUID, Birth> births = new HashMap<>();
    private final Map<UUID, WeakReference<Projectile>> objects = new HashMap<>();
    public ProjectileService(MinecraftServer server, InstanceService instances) { this.server = server; this.instances = instances; }
    private ServerLevel level() { return server.getLevel(InstanceServiceDimension.KEY); }
    private static boolean known(Projectile projectile) {
        return projectile.getClass() == Arrow.class || projectile.getClass() == SpectralArrow.class || projectile.getClass() == ThrownTrident.class || projectile.getClass() == Snowball.class;
    }
    private static String type(Entity entity) { return String.valueOf(ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())); }
    private static String caps(Entity entity) {
        var nbt = entity.saveWithoutId(new CompoundTag());
        if (nbt.contains("ForgeCaps") && !nbt.contains("ForgeCaps", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.projectile.asset_changed"); }
        return RewardPayload.sha256(RewardCodec.canonical(nbt.getCompound("ForgeCaps")));
    }
    private static boolean emptyInventory(Entity entity) {
        if (entity.isPassenger() || entity.isVehicle()) { return false; }
        boolean[] empty = {true}; entity.getCapability(ForgeCapabilities.ITEM_HANDLER).ifPresent(handler -> {
            if (handler.getSlots() > 64) { empty[0] = false; return; }
            for (int slot = 0; slot < handler.getSlots(); slot++) { if (!handler.getStackInSlot(slot).isEmpty()) { empty[0] = false; break; } }
        }); return empty[0];
    }
    private static boolean disposable(Projectile projectile) {
        if (!known(projectile) || !emptyInventory(projectile) || projectile instanceof ThrownTrident) { return false; }
        return projectile instanceof AbstractArrow arrow ? arrow.pickup != AbstractArrow.Pickup.ALLOWED : projectile.getClass() == Snowball.class;
    }
    private InstanceService.RuntimeRun run(UUID projectile) {
        return instances.runs().stream().filter(candidate -> candidate.record.projectiles.containsKey(projectile)).findFirst().orElse(null);
    }
    public boolean tracked(Entity entity) {
        if (!(entity instanceof Projectile)) { return false; } var run = run(entity.getUUID());
        return run != null && run.record.projectiles.get(entity.getUUID()).entityType.equals(type(entity));
    }
    public int heldFor(UUID player) {
        if (level() == null) { return 0; }
        return (int) instances.runs().stream().flatMap(run -> run.record.projectiles.values().stream()).filter(lease -> player.equals(lease.player) && lease.state == ProjectileLease.State.HELD)
                .map(lease -> level().getEntity(lease.id)).filter(Objects::nonNull).filter(entity -> !entity.isRemoved()).count();
    }
    private boolean identity(Projectile projectile, InstanceService.RuntimeRun run, ProjectileLease lease) {
        var object = objects.get(projectile.getUUID());
        return object != null && object.get() == projectile && savedIdentity(projectile, run, lease);
    }
    private boolean savedIdentity(Projectile projectile, InstanceService.RuntimeRun run, ProjectileLease lease) {
        var data = projectile.getPersistentData().getCompound("saodg"); var parent = projectile.getOwner();
        return known(projectile) && projectile.level() instanceof ServerLevel world && world.getServer() == server && lease.entityType.equals(type(projectile))
                && data.hasUUID("projectile_nonce") && data.getUUID("projectile_nonce").equals(lease.nonce) && data.hasUUID("run_id") && data.getUUID("run_id").equals(run.record.id)
                && (parent == null || parent.getUUID().equals(lease.parent));
    }
    public void ownerAssigned(Projectile projectile, Entity parent) {
        if (!server.isSameThread() || projectile.level() != level() || projectile.tickCount != 0 || !known(projectile)
                || parent == null || parent == projectile || level().getEntity(projectile.getUUID()) != null || tracked(projectile)) { return; }
        var run = instances.run(instances.ownerOf(parent));
        if (run == null || run.layout == null || !instances.healthy() || !run.record.phase.isCombatTimed() || !instances.effectAllowed(parent)
                || !instances.encounters().legalPosition(run, parent)) { return; }
        var room = instances.encounters().roomAt(run, parent.blockPosition()); if (room == null) { return; }
        long now = level().getGameTime(); births.entrySet().removeIf(value -> value.getValue().object().get() == null || now - value.getValue().observed() > 40);
        if (births.size() >= 512) { return; }
        births.put(projectile.getUUID(), new Birth(new WeakReference<>(projectile), run.record.id, parent.getUUID(), instances.contributingPlayer(parent), parent.position(), room.index(), now));
    }
    private boolean live(Projectile projectile, InstanceService.RuntimeRun run, ProjectileLease lease) {
        return run != null && instances.healthy() && run.record.phase.isCombatTimed() && lease.state == ProjectileLease.State.ACTIVE
                && projectile.level() == level() && !projectile.isRemoved() && identity(projectile, run, lease)
                && level().getGameTime() < lease.expires && emptyInventory(projectile) && lease.capabilities.equals(caps(projectile));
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
        return run != null && instances.healthy() && run.record.phase.isCombatTimed() && !run.record.eliminated.contains(player.getUUID()) && instances.canAct(player.getUUID())
                && run.record.projectiles.size() + reserve <= HISTORY_LIMIT
                && instances.encounters().legalPosition(run, player) && activeCount(run) + reserve <= ACTIVE_LIMIT;
    }
    private long activeCount(InstanceService.RuntimeRun run) {
        return run.record.projectiles.values().stream().filter(lease -> lease.state != ProjectileLease.State.RETIRED)
                .map(lease -> level().getEntity(lease.id)).filter(Objects::nonNull).filter(entity -> !entity.isRemoved()).count();
    }
    public void joined(Projectile projectile, boolean loadedFromDisk) throws IOException {
        if (!server.isSameThread() || projectile.level() != level()) { return; }
        var existing = run(projectile.getUUID());
        if (existing != null) {
            // A loaded object may rebind to its journal. A new /summon object cannot take over the same UUID/nonce.
            if (loadedFromDisk && savedIdentity(projectile, existing, existing.record.projectiles.get(projectile.getUUID()))) { objects.put(projectile.getUUID(), new WeakReference<>(projectile)); }
            return;
        }
        if (loadedFromDisk || projectile.tickCount != 0 || !known(projectile) || !emptyInventory(projectile) || !instances.healthy()) { return; }
        Birth birth = births.remove(projectile.getUUID());
        if (birth == null || birth.object().get() != projectile || level().getGameTime() - birth.observed() > 40) { return; }
        var run = instances.run(birth.run());
        if (run == null || run.layout == null || !run.record.phase.isCombatTimed() || !instances.inside(run, projectile.blockPosition())) { return; }
        Entity parent = projectile.getOwner(); if (parent != null && !parent.getUUID().equals(birth.parent())) { return; }
        int depth = 0; UUID ancestor = birth.parent();
        while (run.record.projectiles.containsKey(ancestor)) { if (++depth >= 8) { throw new IOException("saodg.projectile.parent_chain"); } ancestor = run.record.projectiles.get(ancestor).parent; }
        if (run.record.projectiles.size() >= HISTORY_LIMIT || activeCount(run) >= ACTIVE_LIMIT) {
            throw new IOException("saodg.projectile.capacity");
        }
        var root = projectile.getPersistentData();
        if (root.contains("saodg") && !root.contains("saodg", Tag.TAG_COMPOUND)) { throw new IOException("saodg.projectile.asset_changed"); }
        var marker = root.getCompound("saodg").copy(); if (marker.contains("projectile_nonce")) { return; }
        UUID nonce = UUID.randomUUID(); long now = level().getGameTime();
        var lease = new ProjectileLease(projectile.getUUID(), birth.parent(), birth.player(), nonce, type(projectile), caps(projectile), disposable(projectile),
                now, Math.addExact(now, 6000), birth.room(), birth.origin());
        marker.putUUID("projectile_nonce", nonce); marker.putUUID("run_id", run.record.id); marker.putString("role", "projectile"); root.put("saodg", marker);
        run.record.projectiles.put(lease.id, lease); objects.put(lease.id, new WeakReference<>(projectile)); instances.checkpoint();
    }
    private boolean path(InstanceService.RuntimeRun run, ProjectileLease lease, Vec3 to) {
        if (!Double.isFinite(to.x) || !Double.isFinite(to.y) || !Double.isFinite(to.z) || lease.position.distanceToSqr(to) > 256 * 256) { return false; }
        int steps = Math.max(1, (int) Math.ceil(lease.position.distanceTo(to))); int previous = lease.room;
        for (int step = 0; step <= steps; step++) {
            var point = lease.position.lerp(to, step / (double) steps); var pos = BlockPos.containing(point);
            if (!instances.inside(run, pos)) { return false; }
            var room = instances.encounters().roomAt(run, pos);
            if (room == null || room.index() != previous && !instances.encounters().canMoveBetween(run, previous, room.index())) { return false; }
            previous = room.index();
        }
        return true;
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
        return projectile.level().dimension().equals(InstanceServiceDimension.KEY) || tracked(projectile)
                || projectile.getOwner() != null && instances.ownerOf(projectile.getOwner()) != null;
    }
    public boolean canPickUp(AbstractArrow arrow, ServerPlayer player) {
        if (!scoped(arrow)) { return true; }
        var run = run(arrow.getUUID()); if (run == null || !instances.healthy() || !run.record.id.equals(instances.ownerOf(player))) { return false; }
        var lease = run.record.projectiles.get(arrow.getUUID());
        var from = instances.encounters().roomAt(run, arrow.blockPosition()); var to = instances.encounters().roomAt(run, player.blockPosition());
        return lease.player != null && identity(arrow, run, lease) && emptyInventory(arrow) && !cn.saodg.platform.forge.AssetGuard.frozen(player)
                && player.distanceToSqr(arrow) <= 9 && from != null && to != null && instances.encounters().canMoveBetween(run, from.index(), to.index())
                && instances.encounters().legalPosition(run, player) && path(run, lease, arrow.position()) && lease.capabilities.equals(caps(arrow));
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
        projectile.setDeltaMovement(Vec3.ZERO); projectile.setNoGravity(true); if (projectile instanceof AbstractArrow arrow) { arrow.setNoPhysics(true); }
    }
    public void tick(InstanceService.RuntimeRun run) throws IOException {
        if (level() == null || !instances.healthy()) { return; }
        for (var lease : run.record.projectiles.values()) {
            Entity found = level().getEntity(lease.id);
            if (!(found instanceof Projectile projectile) || projectile.isRemoved()) { continue; }
            boolean okay = live(projectile, run, lease) && path(run, lease, projectile.position());
            if (okay) { lease.position = projectile.position(); var room = instances.encounters().roomAt(run, projectile.blockPosition()); if (room != null) { lease.room = room.index(); } continue; }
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
    }
}
