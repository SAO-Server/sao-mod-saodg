package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** Server-owned positions for revealed, living required enemies in the viewer's own instance only. */
public final class EnemyHighlights {
    public static ListTag project(InstanceService service, InstanceService.RuntimeRun run, ServerPlayer viewer) {
        var result = new ListTag();
        if (service.runForPlayer(viewer.getUUID()) != run || !run.record.members.contains(viewer.getUUID())
                || run.record.eliminated.contains(viewer.getUUID()) || viewer.isSpectator()
                || !viewer.level().dimension().equals(InstanceServiceDimension.KEY) || !run.record.phase.isCombatTimed()) { return result; }
        for (var registration : run.record.managed.values()) {
            if (result.size() >= 64) { break; }
            if (!registration.required() || run.record.confirmedEnemyDeaths.contains(registration.id())) { continue; }
            var entity = viewer.server.getLevel(InstanceServiceDimension.KEY).getEntity(registration.id());
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || !service.isRegisteredEnemy(run, entity)) { continue; }
            var metadata = entity.getPersistentData().getCompound("saodg");
            if (!metadata.contains("glow_at", Tag.TAG_LONG) || entity.level().getGameTime() < metadata.getLong("glow_at")) { continue; }
            var box = entity.getBoundingBox(); var value = new CompoundTag();
            value.putUUID("id", entity.getUUID()); value.putInt("entity", entity.getId());
            value.putDouble("x", box.minX); value.putDouble("y", box.minY); value.putDouble("z", box.minZ);
            value.putDouble("max_x", box.maxX); value.putDouble("max_y", box.maxY); value.putDouble("max_z", box.maxZ);
            result.add(value);
        }
        return result;
    }
    private EnemyHighlights() {}
}
