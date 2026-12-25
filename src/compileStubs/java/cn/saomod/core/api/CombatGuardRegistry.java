package cn.saomod.core.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** Compile-time stub matching sao-mod-core API signatures. Never packaged. */
public final class CombatGuardRegistry {
    @FunctionalInterface
    public interface DamageGuard {
        boolean allowSkillAttack(ServerPlayer attacker, LivingEntity target);
    }

    @FunctionalInterface
    public interface HealingGuard {
        boolean allowSkillHeal(ServerPlayer healer, ServerPlayer target);
    }

    @FunctionalInterface
    public interface CompanionGuard {
        boolean allowPetDeploy(ServerPlayer owner);
    }

    @FunctionalInterface
    public interface ExperienceGuard {
        boolean allowExternalKillXp(ServerPlayer killer, Mob victim);
    }

    @FunctionalInterface
    public interface LootGuard {
        boolean allowMoonlightDrop(Entity victim, DamageSource source);
    }

    @FunctionalInterface
    public interface NativeKillLootGuard {
        boolean allowNativeKillLoot(Mob victim, DamageSource source);
    }

    CombatGuardRegistry() {}

    public void registerDamageGuard(DamageGuard guard) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public void registerHealingGuard(HealingGuard guard) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public void registerCompanionGuard(CompanionGuard guard) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public void registerExperienceGuard(ExperienceGuard guard) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public void registerLootGuard(LootGuard guard) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }

    public void registerNativeKillLootGuard(NativeKillLootGuard guard) {
        throw new UnsupportedOperationException("Compile-time stub only");
    }
}
