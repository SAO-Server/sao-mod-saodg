package cn.saodg.platform.forge.entity;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.level.Level;

/** Large native melee body. Forge griefing is denied separately for all dungeon enemies. */
public final class DungeonBrute extends Ravager {
    public DungeonBrute(EntityType<? extends Ravager> type, Level level) { super(type, level); }

    @Override public boolean canAttack(LivingEntity target) {
        return target instanceof ServerPlayer && SaodgApi.canHarm(this, target) && super.canAttack(target);
    }
}
