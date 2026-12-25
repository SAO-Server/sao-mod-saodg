package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import cn.saodg.platform.forge.block.RewardChestTier;
import cn.saodg.platform.forge.entity.DungeonRewardChest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder("saodg_completion_rewards")
@PrefixGameTestTemplate(false)
public final class RewardChestEntityGameTest {
    @GameTest(template = "empty", timeoutTicks = 400, batch = "five_tier_receipts")
    public static void fiveTierClaimSharesTheExistingReceiptAndDiskRecoveryContract(GameTestHelper helper) throws Exception {
        RewardGameTest.nativeTransactionsAndActualDiskFaultRecovery(helper);
    }

    @SuppressWarnings("unchecked")
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void scaledEntityUsesRealInteractionEventsAndExactOwnership(GameTestHelper helper) throws Exception {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        int cellSize = cn.saodg.bootstrap.Saodg.CONTENT.snapshot().rooms().values().iterator().next().shape().cellSize();
        int stride = cellSize + 1;
        int x = (1024 + Layout.BOSS_ARENA_ORIGIN.x() * stride + cellSize / 2) >> 4;
        int z = (Layout.BOSS_ARENA_ORIGIN.z() * stride + cellSize / 2) >> 4;
        for (int dx = -1; dx <= 1; dx++) { for (int dz = -1; dz <= 1; dz++) { level.setChunkForced(x + dx, z + dz, true); } }
        helper.runAfterDelay(20, () -> {
            try { verifyInteraction(helper); }
            catch (Exception error) { throw new IllegalStateException(error); }
        });
    }
    @SuppressWarnings("unchecked")
    private static void verifyInteraction(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server); var content = service.content();
        var level = server.getLevel(InstanceServiceDimension.KEY);
        var actors = new ArrayList<ExitPortalGameTest.Actor>();
        var restored = new LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var runs = (Map<UUID, InstanceService.RuntimeRun>) ExitPortalGameTest.field(service, "runs");
        var players = (Map<UUID, UUID>) ExitPortalGameTest.field(service, "playerRuns");
        var created = new ArrayList<net.minecraft.world.entity.Entity>();
        UUID id = UUID.randomUUID();
        int cellSize = content.rooms().values().iterator().next().shape().cellSize();
        int stride = cellSize + 1;
        int chunkX = (1024 + Layout.BOSS_ARENA_ORIGIN.x() * stride + cellSize / 2) >> 4;
        int chunkZ = (Layout.BOSS_ARENA_ORIGIN.z() * stride + cellSize / 2) >> 4;
        Runnable cleanup = () -> {
            for (int dx = -1; dx <= 1; dx++) { for (int dz = -1; dz <= 1; dz++) { level.setChunkForced(chunkX + dx, chunkZ + dz, false); } }
            runs.remove(id); created.stream().filter(Objects::nonNull).forEach(net.minecraft.world.entity.Entity::discard);
            for (var actor : actors) { players.remove(actor.player().getUUID()); server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll(); }
            restored.forEach((at, state) -> level.setBlock(at, state, 2));
            try { service.checkpoint(); } catch (Exception error) { throw new IllegalStateException(error); }
        };
        try {
            for (String name : List.of("chest_first", "chest_second", "chest_foreign")) { actors.add(ExitPortalGameTest.actor(helper, name)); }
            var first = actors.get(0).player(); var second = actors.get(1).player(); var foreign = actors.get(2).player();
            var blood = content.rooms().values().stream().filter(r -> r.kind() == Layout.Kind.OUTPOST)
                    .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
            var boss = content.rooms().values().stream().filter(r -> r.kind() == Layout.Kind.BOSS)
                    .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
            var entry = new Layout.PlacedRoom(0, blood.id(), Layout.Kind.OUTPOST, new Cell(0, 0), 0, blood.shape(), blood.template().ports());
            var arena = new Layout.PlacedRoom(1, boss.id(), Layout.Kind.BOSS, Layout.BOSS_ARENA_ORIGIN, 0, boss.shape(), boss.template().ports());
            var layout = new Layout(17, content.hash(), List.of(entry, arena), List.of(new Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
            var record = new RunRecord(id, 1, List.of(first.getUUID(), second.getUUID()), layout, content, content.dungeons().get("saodg:ruins_01"), "trial");
            record.phase = RunPhase.SETTLING; var run = new InstanceService.RuntimeRun(record, layout, content); run.rewardUntil = server.getTickCount() + 400;
            runs.put(id, run); players.put(first.getUUID(), id); players.put(second.getUUID(), id);
            var center = RewardChestScene.center(run, arena);
            for (var at : BlockPos.betweenClosed(center.offset(-12, -1, -12), center.offset(12, 7, 12))) {
                restored.put(at.immutable(), level.getBlockState(at)); level.setBlock(at, (at.getY() == center.getY() - 1 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
            }
            var tiers = List.of(RewardChestTier.values());
            var defaultChest = SaodgRegistries.REWARD_CHEST_ENTITY.get().create(level);
            helper.assertTrue(defaultChest != null && defaultChest.getBbWidth() == RewardChestTier.COMMON.width()
                    && defaultChest.getBbHeight() == RewardChestTier.COMMON.height(), "Default white spawn bounds are correct even when no non-default tier metadata is sent");
            for (int count = 1; count <= 4; count++) {
                RewardChestScene.place(service, run, level, tiers.subList(0, count));
                created.addAll(run.rewardChests.keySet().stream().map(level::getEntity).toList());
                helper.assertTrue(created.size() == count, "Only unlocked tiers appear at the fixed corners");
                for (var entity : created) {
                    var box = (DungeonRewardChest) entity;
                    var slot = cn.saodg.domain.reward.RewardChestLayout.slot(box.tier().ordinal(), 0);
                    helper.assertTrue(box.position().distanceToSqr(Vec3.atBottomCenterOf(center).add(slot.x(), 0, slot.z())) < .001,
                            "Adding tiers never moves earlier corner boxes or puts one of the first four tiers in the center");
                }
                created.forEach(net.minecraft.world.entity.Entity::discard); created.clear();
                run.rewardChest = null; run.rewardChestEntity = null; run.rewardChests.clear();
            }
            run.rewardChest = RewardChestScene.place(service, run, level, tiers);
            created.addAll(run.rewardChests.keySet().stream().map(level::getEntity).toList());
            var chest = (DungeonRewardChest) created.stream().filter(entity -> ((DungeonRewardChest) entity).tier() == RewardChestTier.AZURE).findFirst().orElseThrow();
            helper.assertTrue(chest != null, "Inserted chest is visible after forced chunk warmup");
            helper.assertTrue(chest.blockPosition().equals(center) && level.getBlockState(center).isAir() && chest.runId().equals(id), "The fifth azure box occupies the room center without replacing the floor");
            helper.assertTrue(run.rewardChests.size() == 5 && run.rewardChests.values().stream().mapToDouble(value -> value.position().x).average().orElseThrow() == center.getX() + .5
                    && run.rewardChests.values().stream().mapToDouble(value -> value.position().z).average().orElseThrow() == center.getZ() + .5, "All five tiers are arranged symmetrically around the actual room center");
            for (var entity : created) {
                var box = (DungeonRewardChest) entity;
                helper.assertTrue(service.settlement().ownsChest(run, box) && box.getBbWidth() == box.tier().width() && box.getBbHeight() == box.tier().height(), "Every tier has an independently registered identity and tier-scaled interaction box");
                helper.assertTrue(created.stream().allMatch(other -> other == box || !other.getBoundingBox().intersects(box.getBoundingBox())), "Adjacent tier interaction boxes do not overlap");
                if (box.tier() != RewardChestTier.AZURE) {
                    var towardCenter = Vec3.atBottomCenterOf(center).subtract(box.position()).normalize();
                    helper.assertTrue(box.getLookAngle().dot(towardCenter) > .9999, "Every corner box faces diagonally inward to the exact center");
                    double diagonalWidth = box.modelScale() * (12 + box.tier().ordinal()) / 16D * Math.sqrt(2);
                    helper.assertTrue(box.getBbWidth() >= diagonalWidth - .0001, "The picking box covers the diagonally rotated case corners");
                }
            }
            var registered = Set.copyOf(run.rewardChests.keySet());
            RewardChestScene.place(service, run, level, tiers);
            helper.assertTrue(registered.equals(run.rewardChests.keySet()), "Reopening settlement reuses every box instead of creating duplicates");
            helper.assertTrue(!chest.getType().canSerialize() && !chest.getType().canSummon() && chest.getAddEntityPacket() != null,
                    "Temporary entities synchronize through Forge but do not create saved or summonable orphan containers");
            var position = chest.position(); chest.move(net.minecraft.world.entity.MoverType.PISTON, new Vec3(10, 0, 0));
            helper.assertTrue(chest.position().equals(position) && !chest.hurt(level.damageSources().generic(), 100), "Pushing and attacking never move or destroy the box");
            for (var actor : actors) { actor.player().setGameMode(GameType.SURVIVAL); ExitPortalGameTest.teleport(service, actor.player(), level, center.offset(4, 0, 0)); }
            helper.assertTrue(!service.settlement().interact(foreign, chest), "Another team's real online player cannot open this chest");
            var forged = SaodgRegistries.REWARD_CHEST_ENTITY.get().create(level); forged.bind(id, RewardChestTier.AZURE);
            forged.moveTo(chest.getX(), chest.getY(), chest.getZ(), 0, 0); level.addFreshEntity(forged); created.add(forged);
            helper.assertTrue(!service.settlement().ownsChest(run, forged) && !service.settlement().interact(first, forged), "A copied type and run UUID without the exact registered entity UUID has no authority"); forged.discard();
            record.phase = RunPhase.BOSS_ACTIVE; helper.assertTrue(!service.settlement().interact(first, chest), "Combat phase refuses reward interaction"); record.phase = RunPhase.SETTLING;
            first.setGameMode(GameType.SPECTATOR); helper.assertTrue(!service.settlement().interact(first, chest), "Spectators cannot open rewards"); first.setGameMode(GameType.SURVIVAL);
            ExitPortalGameTest.teleport(service, first, level, center.offset(12, 0, 0)); helper.assertTrue(!service.settlement().interact(first, chest), "Remote calls cannot open a real chest");
            ExitPortalGameTest.teleport(service, first, level, center.offset(4, 0, 0));
            var wall = center.offset(2, 1, 0); var before = level.getBlockState(wall); level.setBlock(wall, Blocks.STONE.defaultBlockState(), 2);
            helper.assertTrue(!service.settlement().interact(first, chest), "Walls block interaction with the enlarged body"); level.setBlock(wall, before, 2);
            var inventory = first.getInventory().save(new net.minecraft.nbt.ListTag()); int offers = service.rewards().offers(first.getUUID()).size();
            var specific = new PlayerInteractEvent.EntityInteractSpecific(first, InteractionHand.MAIN_HAND, chest, new Vec3(1, 1, 0));
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(specific);
            helper.assertTrue(specific.isCanceled() && specific.getCancellationResult() == InteractionResult.SUCCESS && chest.open(), "Actual specific entity event opens the personal menu despite the general dungeon entity-interaction ban");
            var generic = new PlayerInteractEvent.EntityInteract(second, InteractionHand.MAIN_HAND, chest); net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(generic);
            helper.assertTrue(generic.isCanceled() && generic.getCancellationResult() == InteractionResult.SUCCESS, "The general entity event also permits an eligible teammate");
            for (int i = 0; i < 10; i++) { helper.assertTrue(service.settlement().interact(first, chest), "Reopening remains a presentation-only action"); }
            helper.assertTrue(inventory.equals(first.getInventory().save(new net.minecraft.nbt.ListTag())) && service.rewards().offers(first.getUUID()).size() == offers,
                    "Repeated presentation never changes inventory, rerolls offers or awards XP");
            int started = chest.tickCount;
            helper.runAfterDelay(80, () -> {
                try { helper.assertTrue(chest.tickCount - started >= 40 && !chest.open() && chest.tier() == RewardChestTier.AZURE, "Forty-tick close keeps tier/identity; elapsed entity ticks=" + (chest.tickCount - started) + ", open=" + chest.open()); helper.succeed(); }
                finally { cleanup.run(); }
            });
        } catch (Exception | AssertionError error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Reward chest entity fixture failed", error); cleanup.run(); throw error; }
    }
}
