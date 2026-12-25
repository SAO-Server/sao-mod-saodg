package cn.saomod.core.api;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Compile-time stub matching sao-mod-core API signatures. Never packaged. */
public final class CombatRulesApi {
    CombatRulesApi() {}

    @Nullable
    public LivingEntity resolveOwner(@Nullable Entity entity) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public boolean isAbilityWeapon(ItemStack stack) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public boolean isCoreBow(ItemStack stack) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public boolean isPet(Entity entity) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    @Nullable
    public UUID petOwner(Entity entity) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public boolean storePet(Entity entity, boolean silent) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public boolean isCoreMonster(Entity entity) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }
}
