package cn.saodg.integration.sao;

import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Core must skip direct kill XP for dungeon mobs and registered enemies. */
public final class SaoExperienceHooks {
    public static boolean scopedEntity(Entity victim) {
        return victim != null && victim.level() instanceof ServerLevel
                && (InstanceServiceDimension.isDungeon(victim.level().dimension()) || SaoManagedDropHooks.isManagedEnemy(victim));
    }

    private SaoExperienceHooks() {}
}
