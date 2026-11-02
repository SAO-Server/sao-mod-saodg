package cn.saodg.platform.forge;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.*;
import net.minecraftforge.registries.ForgeRegistries;

/** Exact vanilla classes only; arbitrary modded subclasses do not gain managed-entity authority. */
public final class RoomEnemyTypes {
    /** Only SAODG's authored constructs use encounter stats; native/vanilla/support bodies keep their own. */
    public static void prepareCombatStats(Mob enemy, double ownHealth, double ownAttack) {
        if (enemy instanceof cn.saodg.platform.forge.entity.DungeonEnemy) {
            java.util.Objects.requireNonNull(enemy.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)).setBaseValue(ownHealth);
            java.util.Objects.requireNonNull(enemy.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)).setBaseValue(ownAttack);
        }
        enemy.setHealth(enemy.getMaxHealth());
    }

    public static boolean matchesSupport(Entity entity) {
        return entity.getType() == SaodgRegistries.ARCHER.get() && entity.getClass() == cn.saodg.platform.forge.entity.DungeonArcher.class
                || entity.getType() == SaodgRegistries.BRUTE.get() && entity.getClass() == cn.saodg.platform.forge.entity.DungeonBrute.class;
    }
    public static boolean disposableSupportEquipment(Entity entity, cn.saodg.infrastructure.persistence.RunRecord.ManagedEntity registration) {
        return matchesSupport(entity) && entity instanceof Mob mob && !mob.canPickUpLoot()
                && registration != null && !registration.equipmentHash().isEmpty()
                && cn.saodg.integration.NativeEncounterEntities.matchesBirthEquipment(mob, registration.equipmentHash());
    }
    public static boolean matchesVanilla(Entity entity) {
        return entity.getType() == EntityType.ZOMBIE && entity.getClass() == Zombie.class
                || entity.getType() == EntityType.HUSK && entity.getClass() == Husk.class
                || entity.getType() == EntityType.SPIDER && entity.getClass() == Spider.class
                || entity.getType() == EntityType.VINDICATOR && entity.getClass() == Vindicator.class;
    }
    public static Mob create(String id, net.minecraft.server.level.ServerLevel level) {
        if (!cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA.contains(id)
                && !cn.saodg.domain.encounter.RoomEnemyRoster.CONSTRUCTS.contains(id)
                && !cn.saodg.domain.encounter.RoomEnemyRoster.SUPPORT.contains(id)
                && !cn.saodg.domain.encounter.RoomEnemyRoster.LARGE.contains(id)) { throw new IllegalArgumentException("unsupported room enemy"); }
        Entity entity = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(id)).create(level);
        if (!(entity instanceof Mob mob)) { throw new IllegalStateException("invalid room enemy factory"); }
        return mob;
    }
    private RoomEnemyTypes() {}
}
