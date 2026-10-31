package cn.saodg.platform.forge.entity;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import java.util.UUID;

/** A temporary immovable librarian. No trades, inventory, drops or client-owned puzzle state. */
public final class DungeonMathNpc extends Villager {
    private UUID runId;
    private int roomId = -1;
    public DungeonMathNpc(EntityType<? extends Villager> type, Level level) {
        super(type, level); setNoAi(true); setSilent(true); setInvulnerable(true); setNoGravity(true);
        setPersistenceRequired(); setCanPickUpLoot(false);
        setVillagerData(getVillagerData().setProfession(VillagerProfession.LIBRARIAN));
        setCustomName(net.minecraft.network.chat.Component.translatable("entity.saodg.math_npc")); setCustomNameVisible(true);
    }
    public UUID runId() { return runId; }
    public int roomId() { return roomId; }
    public void bind(UUID run, int room) {
        if (level().isClientSide || runId != null || run == null || room < 0 || room >= 36) { throw new IllegalStateException("invalid NPC binding"); }
        runId = run; roomId = room;
    }
    public InteractionResult talk(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) { return InteractionResult.FAIL; }
        if (level().isClientSide) { return InteractionResult.SUCCESS; }
        if (!(player instanceof ServerPlayer member)) { return InteractionResult.FAIL; }
        var service = InstanceService.find(member.server);
        return service != null && service.encounters().math().talk(member, this) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
    @Override public InteractionResult mobInteract(Player player, InteractionHand hand) { return talk(player, hand); }
    @Override public void tick() {
        super.tick(); setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        if (!level().isClientSide) {
            var service = InstanceService.find(((net.minecraft.server.level.ServerLevel) level()).getServer());
            var run = service == null ? null : service.run(runId);
            if (service == null || run == null || !run.record.phase.isCombatTimed() || !service.encounters().math().owns(this)) { discard(); }
        }
    }
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    @Override protected boolean canAddPassenger(net.minecraft.world.entity.Entity entity) { return false; }
    @Override public void move(net.minecraft.world.entity.MoverType type, net.minecraft.world.phys.Vec3 movement) {}
}
