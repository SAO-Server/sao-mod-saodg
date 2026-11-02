package cn.saodg.platform.forge.entity;

import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.block.RewardChestTier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

import java.util.Optional;
import java.util.UUID;

/** An immovable, temporary entrance to personal rewards. It owns no inventory or reward payload. */
public final class DungeonRewardChest extends Entity {
    public static final float MODEL_SCALE = 1.8F;
    public static final float WIDTH = MODEL_SCALE;
    public static final float HEIGHT = MODEL_SCALE * 19F / 16F;
    private static final EntityDataAccessor<Integer> TIER = SynchedEntityData.defineId(DungeonRewardChest.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> OPEN = SynchedEntityData.defineId(DungeonRewardChest.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<UUID>> RUN = SynchedEntityData.defineId(DungeonRewardChest.class, EntityDataSerializers.OPTIONAL_UUID);
    private long closeAt;

    public DungeonRewardChest(EntityType<? extends DungeonRewardChest> type, Level level) {
        super(type, level); noPhysics = true; setNoGravity(true); setInvulnerable(true); refreshDimensions();
    }
    @Override protected void defineSynchedData() {
        entityData.define(TIER, 0); entityData.define(OPEN, false); entityData.define(RUN, Optional.empty());
    }
    public void bind(UUID run, RewardChestTier tier) {
        if (level().isClientSide || entityData.get(RUN).isPresent()) { throw new IllegalStateException("reward chest already bound or on client"); }
        entityData.set(RUN, Optional.of(run)); entityData.set(TIER, tier.ordinal()); refreshDimensions();
    }
    public UUID runId() { return entityData.get(RUN).orElse(null); }
    public RewardChestTier tier() { return RewardChestTier.values()[Math.max(0, Math.min(RewardChestTier.values().length - 1, entityData.get(TIER)))]; }
    public float modelScale() { return tier().scale(); }
    @Override public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return net.minecraft.world.entity.EntityDimensions.fixed(tier().width(), tier().height());
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (TIER.equals(key)) { refreshDimensions(); }
    }
    public boolean open() { return entityData.get(OPEN); }
    public void showOpen() {
        if (level().isClientSide) { return; }
        entityData.set(OPEN, true); closeAt = level().getGameTime() + 40;
        level().playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.CHEST_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, .8F, .85F);
        ((net.minecraft.server.level.ServerLevel) level()).sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                getX(), getY() + modelScale(), getZ(), 24, 1, .4, 1, .2);
    }
    @Override public void tick() {
        super.tick(); setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        if (level().isClientSide && tickCount % 5 == 0) { cn.saodg.platform.forge.RewardChestScene.animate(level(), position(), tier(), modelScale()); }
        if (!level().isClientSide && open() && level().getGameTime() >= closeAt) {
            entityData.set(OPEN, false);
            level().playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.CHEST_CLOSE, net.minecraft.sounds.SoundSource.BLOCKS, .6F, .85F);
        }
    }
    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) { return InteractionResult.FAIL; }
        if (level().isClientSide) { return InteractionResult.SUCCESS; }
        if (!(player instanceof ServerPlayer member)) { return InteractionResult.FAIL; }
        var service = InstanceService.find(member.server);
        return service != null && service.settlement().interact(member, this) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
    @Override public boolean isPickable() { return true; }
    @Override public net.minecraft.world.phys.AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(1.25); }
    @Override public boolean isPushable() { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) { return false; }
    @Override public void move(net.minecraft.world.entity.MoverType type, net.minecraft.world.phys.Vec3 movement) {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
