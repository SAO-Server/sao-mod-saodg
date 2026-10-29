package cn.saodg.application;

import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Skill owners retain their movement formula; this policy checks the instance path and final volume. */
public final class SkillMovementPolicy {
    private static boolean scoped(Entity entity) { return entity.level().dimension().equals(InstanceServiceDimension.KEY) || cn.saodg.api.SaodgApi.isManaged(entity); }
    public static boolean allows(Entity entity, Vec3 destination, boolean teleport) {
        return allows(entity, destination, teleport, 64);
    }
    /** Native companions may catch up across a large room; keep the scan bounded by a whole instance. */
    public static boolean allowsCompanionTeleport(Entity entity, Vec3 destination) {
        return allows(entity, destination, true, 512);
    }
    private static boolean allows(Entity entity, Vec3 destination, boolean teleport, int maximumDistance) {
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        if (!scoped(entity)) { return true; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(service.ownerOf(entity));
        if (run == null || run.layout == null || !service.healthy() || !run.record.phase.isCombatTimed() || !service.encounters().legalPosition(run, entity)
                || !Double.isFinite(destination.x) || !Double.isFinite(destination.y) || !Double.isFinite(destination.z) || entity.position().distanceToSqr(destination) > maximumDistance * maximumDistance) { return false; }
        Vec3 from = entity.position(); var initial = service.encounters().roomAt(run, entity.blockPosition()); int previous = initial.index();
        int steps = Math.max(1, (int) Math.ceil(from.distanceTo(destination) * 2));
        for (int index = 0; index <= steps; index++) {
            BlockPos pos = BlockPos.containing(from.lerp(destination, index / (double) steps));
            var room = service.encounters().roomAt(run, pos);
            if (!service.inside(run, pos) || room == null || !service.encounters().canMoveBetween(run, previous, room.index())) { return false; }
            previous = room.index();
        }
        var body = entity.getBoundingBox().move(destination.subtract(from));
        for (double x : new double[] {body.minX, body.maxX - 1.0E-6}) {
            for (double z : new double[] {body.minZ, body.maxZ - 1.0E-6}) {
                var bottom = BlockPos.containing(x, body.minY, z); var top = BlockPos.containing(x, body.maxY - 1.0E-6, z);
                var room = service.encounters().roomAt(run, bottom);
                if (!service.inside(run, bottom) || !service.inside(run, top) || room == null
                        || !service.encounters().canMoveBetween(run, previous, room.index())) { return false; }
            }
        }
        return !teleport || level.noCollision(entity, body);
    }
    public static void arrived(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(service.ownerOf(entity));
        if (run != null && run.layout != null) { service.encounters().authorizedSkillLocation(run, entity); }
    }
    private SkillMovementPolicy() {}
}
