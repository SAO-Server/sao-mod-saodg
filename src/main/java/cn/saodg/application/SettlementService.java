package cn.saodg.application;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.StructurePlacer;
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
        var boss = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var definition = run.snapshot.rooms().get(boss.definitionId());
        var world = server.getLevel(InstanceServiceDimension.KEY);
        BlockPos center = StructurePlacer.world(run.record.slot, boss, definition, definition.arrival());
        var tier = cn.saodg.platform.forge.block.RewardChestTier.COMMON;
        var profile = run.snapshot.rewards().get(run.record.rewardProfile);
        if (profile != null) {
            int score = instances.encounters().score(run).total();
            tier = profile.chests().stream().filter(chest -> chest.minimumScore() <= score)
                    .max(java.util.Comparator.comparingInt(cn.saodg.domain.reward.RewardProfile.Chest::minimumScore))
                    .map(chest -> cn.saodg.platform.forge.block.RewardChestTier.forChoice(chest.id())).orElse(tier);
        }
        for (var offset : new int[][] {{3, 0}, {-3, 0}, {0, 3}, {0, -3}}) {
            BlockPos at = center.offset(offset[0], 0, offset[1]);
            if (!world.getBlockState(at).isAir() || !world.getBlockState(at.above()).isAir() || world.getBlockEntity(at) != null
                    || world.getBlockState(at.below()).getCollisionShape(world, at.below()).isEmpty()) { continue; }
            run.rewardChest = at; run.rewardUntil = server.getTickCount() + STAY_TICKS;
            if (!world.setBlock(at, SaodgRegistries.REWARD_CHEST.get().defaultBlockState()
                    .setValue(cn.saodg.platform.forge.block.RewardChestBlock.TIER, tier)
                    .setValue(cn.saodg.platform.forge.block.RewardChestBlock.FACING, net.minecraft.core.Direction.getNearest(-offset[0], 0, -offset[1])), 2 | 16)) { throw new IOException("reward chest placement rejected"); }
            for (var id : run.record.members) {
                var member = server.getPlayerList().getPlayer(id);
                if (member != null) { member.sendSystemMessage(Component.translatable("saodg.settlement.begin", STAY_TICKS / 20)); }
            }
            return;
        }
        throw new IOException("no safe reward chest position in boss room");
    }
    public boolean interact(ServerPlayer player, BlockPos at) {
        if (!player.server.isSameThread() || player.hasDisconnected()) { return false; }
        var run = instances.runForPlayer(player.getUUID());
        if (run == null || run.record.phase != RunPhase.SETTLING || run.rewardChest == null || !at.equals(run.rewardChest)
                || player.server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive() || player.isSpectator()
                || !instances.healthy() || !instances.canAct(player.getUUID()) || !player.level().dimension().equals(InstanceServiceDimension.KEY)
                || !player.level().getBlockState(at).is(SaodgRegistries.REWARD_CHEST.get())
                || !instances.encounters().roomInteraction().reachable(player, at)) { return false; }
        ((cn.saodg.platform.forge.block.RewardChestBlock) SaodgRegistries.REWARD_CHEST.get()).open(player.serverLevel(), at);
        instances.ui().openRewardChest(player); return true;
    }
    public void tick(InstanceService.RuntimeRun run, net.minecraft.server.MinecraftServer server) throws IOException {
        if (server.getTickCount() >= run.rewardUntil) {
            run.record.phase = RunPhase.RETURNING; run.record.revision++; instances.checkpoint(); return;
        }
        for (var id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || run.record.eliminated.contains(id)) { continue; }
            var room = instances.encounters().roomAt(run, player.blockPosition());
            var boss = run.layout.rooms().stream().filter(value -> value.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
            if (room == null || room.index() != boss.index()) { instances.teleportToRoom(run, player, boss.index()); }
            if (server.getTickCount() % 20 == 0) { player.displayClientMessage(Component.translatable("saodg.settlement.remaining", (run.rewardUntil - server.getTickCount() + 19) / 20), true); }
        }
    }
}
