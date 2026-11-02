package cn.saodg.platform.forge.entity;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.level.Level;

/** Native bow AI, with an independent dungeon identity and no daylight attrition. */
public final class DungeonArcher extends Skeleton {
    public DungeonArcher(EntityType<? extends Skeleton> type, Level level) { super(type, level); }

    @Override protected boolean isSunBurnTick() { return false; }

    @Override public void reassessWeaponGoal() {
        super.reassessWeaponGoal();
        if (!level().isClientSide && getMainHandItem().is(net.minecraft.world.item.Items.BOW)) {
            for (var goal : java.util.List.copyOf(goalSelector.getAvailableGoals())) {
                if (goal.getGoal() instanceof net.minecraft.world.entity.ai.goal.RangedBowAttackGoal<?>) { goalSelector.removeGoal(goal.getGoal()); }
            }
            goalSelector.addGoal(4, new net.minecraft.world.entity.ai.goal.RangedBowAttackGoal<>(this, 1, 40, 32));
        }
    }

    @Override protected net.minecraft.world.entity.projectile.AbstractArrow getArrow(net.minecraft.world.item.ItemStack stack, float power) {
        var arrow = super.getArrow(stack, power);
        var attack = getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        if (attack != null && getPersistentData().getCompound("saodg").getBoolean("tuned_arrows")) { arrow.setBaseDamage(attack.getValue() / 3.0); }
        return arrow;
    }

    @Override public boolean canAttack(LivingEntity target) {
        return target instanceof ServerPlayer && SaodgApi.canHarm(this, target) && super.canAttack(target);
    }
}
