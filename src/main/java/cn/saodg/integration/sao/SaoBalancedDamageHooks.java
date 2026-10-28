package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;

/** Reads the same native damage attribution used by the balance owner, without changing damage. */
public final class SaoBalancedDamageHooks {
    public static boolean allowed(LivingEntity target, DamageSource damage) {
        if (target == null || damage == null) { return false; }
        var source = damage.getDirectEntity() instanceof Projectile ? damage.getDirectEntity() : damage.getEntity();
        if (source == null) { return !target.level().dimension().equals(InstanceServiceDimension.KEY) && !SaodgApi.isManaged(target); }
        return SaodgApi.canHarm(source, target);
    }
    private SaoBalancedDamageHooks() {}
}
