package cn.saodg.platform.forge.entity;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;

/** Own entity types avoid SAO floor-boss and vanilla kill-task identities. */
public final class DungeonEnemy extends Zombie {
    private static final EntityDataAccessor<Integer> SENTINEL_PHASE = SynchedEntityData.defineId(DungeonEnemy.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SENTINEL_ATTACK = SynchedEntityData.defineId(DungeonEnemy.class, EntityDataSerializers.INT);
    public DungeonEnemy(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(false);
        xpReward = 0;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData(); entityData.define(SENTINEL_PHASE, 0); entityData.define(SENTINEL_ATTACK, -1);
    }
    public int sentinelPhase() { return entityData.get(SENTINEL_PHASE); }
    public int sentinelAttack() { return entityData.get(SENTINEL_ATTACK); }
    /** Presentation only. AI decisions and damage always remain in EncounterService. */
    public void sentinelPresentation(int phase, int attack) {
        if (level().isClientSide || phase < 0 || phase > 4 || attack < -1 || attack > 2) { return; }
        entityData.set(SENTINEL_PHASE, phase); entityData.set(SENTINEL_ATTACK, attack);
    }

    @Override
    protected boolean isSunSensitive() { return false; }

    @Override
    public boolean canAttack(LivingEntity target) {
        return target instanceof ServerPlayer player && SaodgApi.sameInstance(this, target)
                && cn.saodg.application.InstanceService.require(player.server).canAct(player.getUUID()) && super.canAttack(target);
    }

    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {}

    @Override
    protected void dropFromLootTable(DamageSource source, boolean recentlyHit) {}

    @Override
    public boolean canBreakDoors() { return false; }

    @Override
    public boolean convertsInWater() { return false; }
}
