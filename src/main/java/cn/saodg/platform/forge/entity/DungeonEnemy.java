package cn.saodg.platform.forge.entity;

import cn.saodg.api.SaodgApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;

/** Own entity types avoid SAO floor-boss and vanilla kill-task identities. */
public final class DungeonEnemy extends Zombie {
    private static final EntityDataAccessor<Integer> SENTINEL_PHASE = SynchedEntityData.defineId(DungeonEnemy.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SENTINEL_ATTACK = SynchedEntityData.defineId(DungeonEnemy.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMBAT_ROLE = SynchedEntityData.defineId(DungeonEnemy.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMBAT_STATE = SynchedEntityData.defineId(DungeonEnemy.class, EntityDataSerializers.INT);
    private long damageSequence;
    public DungeonEnemy(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(false);
        xpReward = 0;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData(); entityData.define(SENTINEL_PHASE, 0); entityData.define(SENTINEL_ATTACK, -1);
        entityData.define(COMBAT_ROLE, -1); entityData.define(COMBAT_STATE, 0);
    }
    public int sentinelPhase() { return entityData.get(SENTINEL_PHASE); }
    public int sentinelAttack() { return entityData.get(SENTINEL_ATTACK); }
    public int combatRole() {
        int role = entityData.get(COMBAT_ROLE);
        if (role >= 0) { return role; }
        if (getType() == cn.saodg.platform.forge.SaodgRegistries.DUELIST.get()) { return 1; }
        if (getType() == cn.saodg.platform.forge.SaodgRegistries.CHANNELER.get()) { return 2; }
        return getType() == cn.saodg.platform.forge.SaodgRegistries.ENEMY.get() ? 0 : -1;
    }
    public int combatState() { return entityData.get(COMBAT_STATE); }
    public long damageSequence() { return damageSequence; }
    public void combatPresentation(int role, int state) {
        if (level().isClientSide || role < 0 || role > 2 || state < 0 || state > 3) { return; }
        entityData.set(COMBAT_ROLE, role); entityData.set(COMBAT_STATE, state);
    }
    @Override public boolean doHurtTarget(Entity target) {
        return (!cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get()
                || getType() != cn.saodg.platform.forge.SaodgRegistries.SENTINEL.get() && combatRole() < 0) && super.doHurtTarget(target);
    }
    @Override public boolean isPushable() { return getType() != cn.saodg.platform.forge.SaodgRegistries.SENTINEL.get() && super.isPushable(); }
    @Override public void push(Entity other) { if (getType() != cn.saodg.platform.forge.SaodgRegistries.SENTINEL.get()) { super.push(other); } }
    @Override protected void pushEntities() { if (getType() != cn.saodg.platform.forge.SaodgRegistries.SENTINEL.get()) { super.pushEntities(); } }
    @Override public boolean hurt(DamageSource source, float amount) {
        float before = getHealth(); boolean result = super.hurt(source, amount);
        if (!level().isClientSide && getHealth() < before) { damageSequence++; }
        return result;
    }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag); if (combatRole() >= 0) { tag.putInt("saodg_combat_role", combatRole()); }
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("saodg_combat_role", net.minecraft.nbt.Tag.TAG_INT) && tag.getInt("saodg_combat_role") >= 0 && tag.getInt("saodg_combat_role") <= 2) {
            entityData.set(COMBAT_ROLE, tag.getInt("saodg_combat_role")); entityData.set(COMBAT_STATE, 0);
        }
    }
    /** Presentation only. AI decisions and damage always remain in EncounterService. */
    public void sentinelPresentation(int phase, int attack) {
        if (level().isClientSide || phase < 0 || phase > 4 || attack < -1 || attack > 4) { return; }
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
