package cn.saodg.platform.forge;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.*;
import net.minecraftforge.registries.ForgeRegistries;

/** Exact vanilla classes only; arbitrary modded subclasses do not gain managed-entity authority. */
public final class RoomEnemyTypes {
    public static boolean matchesVanilla(Entity entity) {
        return entity.getType() == EntityType.ZOMBIE && entity.getClass() == Zombie.class
                || entity.getType() == EntityType.HUSK && entity.getClass() == Husk.class
                || entity.getType() == EntityType.SPIDER && entity.getClass() == Spider.class
                || entity.getType() == EntityType.VINDICATOR && entity.getClass() == Vindicator.class;
    }
    public static Mob create(String id, net.minecraft.server.level.ServerLevel level) {
        if (!cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(id)
                && !cn.saodg.domain.encounter.RoomEnemyRoster.CONSTRUCTS.contains(id)) { throw new IllegalArgumentException("unsupported room enemy"); }
        Entity entity = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(id)).create(level);
        if (!(entity instanceof Mob mob)) { throw new IllegalStateException("invalid room enemy factory"); }
        return mob;
    }
    private RoomEnemyTypes() {}
}
