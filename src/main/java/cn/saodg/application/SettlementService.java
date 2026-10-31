package cn.saodg.application;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;

/** A physical entrance to personal persisted offers; never a shared inventory. */
public final class SettlementService {
    public static final int STAY_TICKS = 2400;
    private final InstanceService instances;
    public SettlementService(InstanceService instances) { this.instances = instances; }
    public void begin(InstanceService.RuntimeRun run, net.minecraft.server.MinecraftServer server) throws IOException {
        if (run.record.phase != RunPhase.SETTLING) { throw new IOException("settlement before boss completion"); }
        if (run.rewardChest != null) { return; }
        var world = server.getLevel(InstanceServiceDimension.KEY);
        var tier = cn.saodg.platform.forge.block.RewardChestTier.COMMON;
        var profile = run.snapshot.rewards().get(run.record.rewardProfile);
        if (profile != null) {
            int score = instances.encounters().score(run).total();
            tier = profile.chests().stream().filter(chest -> chest.minimumScore() <= score)
                    .max(java.util.Comparator.comparingInt(cn.saodg.domain.reward.RewardProfile.Chest::minimumScore))
                    .map(chest -> cn.saodg.platform.forge.block.RewardChestTier.forChoice(chest.id())).orElse(tier);
        }
        run.rewardChest = cn.saodg.platform.forge.RewardChestScene.place(instances, run, world, tier);
        run.rewardUntil = server.getTickCount() + STAY_TICKS;
        try { run.exitPortal = cn.saodg.platform.forge.ExitPortalScene.place(instances, run, world); }
        catch (IOException error) {
            // Completed reward offers remain valid even if no safe furnishing site exists.
            cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG victory gate unavailable in {}; command return remains available", run.record.id, error);
        }
        for (var id : run.record.members) {
            var member = server.getPlayerList().getPlayer(id);
            if (member != null) {
                member.sendSystemMessage(Component.translatable(run.exitPortal == null ? "saodg.settlement.begin_fallback" : "saodg.settlement.begin", STAY_TICKS / 20));
            }
        }
    }
    public boolean isExitPortal(InstanceService.RuntimeRun run, BlockPos at) {
        return run != null && run.record.phase == RunPhase.SETTLING && run.exitPortal != null && run.exitPortal.aperture().contains(at);
    }
    public boolean enterExitPortal(ServerPlayer player, BlockPos at) throws IOException {
        var run = instances.runForPlayer(player.getUUID());
        if (!player.server.isSameThread() || player.hasDisconnected() || player.server.getPlayerList().getPlayer(player.getUUID()) != player
                || !instances.healthy() || !instances.canAct(player.getUUID()) || !player.level().dimension().equals(InstanceServiceDimension.KEY)
                || !isExitPortal(run, at) || !run.record.members.contains(player.getUUID()) || run.record.eliminated.contains(player.getUUID())
                || !instances.pendingReturn(run, player.getUUID())
                || !player.level().getBlockState(at).is(SaodgRegistries.EXIT_PORTAL.get())
                || !player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(at))) { return false; }
        // Leave already journals the companion handoff and original return location; rewards are not claimed here.
        instances.leave(player);
        return true;
    }
    public boolean interact(ServerPlayer player, BlockPos at) {
        // Settlement boxes are entities; legacy placed blocks have no reward authority.
        return false;
    }
    public boolean ownsChest(InstanceService.RuntimeRun run, net.minecraft.world.entity.Entity entity) {
        return entity instanceof cn.saodg.platform.forge.entity.DungeonRewardChest chest && !chest.isVehicle() && !chest.isPassenger()
                && run.rewardChestEntity != null && run.rewardChestEntity.equals(chest.getUUID()) && run.record.id.equals(chest.runId());
    }
    public boolean interact(ServerPlayer player, cn.saodg.platform.forge.entity.DungeonRewardChest chest) {
        if (!player.server.isSameThread() || player.hasDisconnected()) { return false; }
        var run = instances.runForPlayer(player.getUUID());
        if (run == null || run.record.phase != RunPhase.SETTLING || run.rewardChest == null || !ownsChest(run, chest) || chest.isRemoved()
                || chest.position().distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(run.rewardChest)) > .001
                || chest.level() != player.level() || player.serverLevel().getEntity(chest.getUUID()) != chest
                || player.server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive() || player.isSpectator()
                || !instances.healthy() || !instances.canAct(player.getUUID()) || !player.level().dimension().equals(InstanceServiceDimension.KEY)
                || !reachable(player, chest)) { return false; }
        chest.showOpen();
        instances.ui().openRewardChest(player); return true;
    }
    private static boolean reachable(ServerPlayer player, cn.saodg.platform.forge.entity.DungeonRewardChest chest) {
        var eye = player.getEyePosition(); var bounds = chest.getBoundingBox();
        var target = bounds.clip(eye, bounds.getCenter()).orElse(bounds.getCenter());
        if (eye.distanceToSqr(target) > 36) { return false; }
        var hit = player.level().clip(new net.minecraft.world.level.ClipContext(eye, target,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || eye.distanceToSqr(hit.getLocation()) + .01 >= eye.distanceToSqr(target);
    }
    public void tick(InstanceService.RuntimeRun run, net.minecraft.server.MinecraftServer server) throws IOException {
        if (server.getTickCount() >= run.rewardUntil) {
            run.record.phase = RunPhase.RETURNING; run.record.revision++; instances.checkpoint(); return;
        }
        for (var id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || run.record.eliminated.contains(id) || instances.runForPlayer(id) != run) { continue; }
            var room = instances.encounters().roomAt(run, player.blockPosition());
            var boss = run.layout.rooms().stream().filter(value -> value.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
            if (room == null || room.index() != boss.index()) { instances.teleportToRoom(run, player, boss.index()); }
            if (server.getTickCount() % 20 == 0) {
                player.displayClientMessage(Component.translatable(run.exitPortal == null ? "saodg.settlement.remaining_fallback" : "saodg.settlement.remaining", (run.rewardUntil - server.getTickCount() + 19) / 20), true);
            }
        }
    }
}
