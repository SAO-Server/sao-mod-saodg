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
    @SuppressWarnings("unchecked")
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void scaledEntityUsesRealInteractionEventsAndExactOwnership(GameTestHelper helper) throws Exception {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        int x = (1024 + Layout.BOSS_ARENA_ORIGIN.x() * 49 + 48) >> 4;
        int z = (Layout.BOSS_ARENA_ORIGIN.z() * 49 + 48) >> 4;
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
        int chunkX = (1024 + Layout.BOSS_ARENA_ORIGIN.x() * 49 + 48) >> 4;
        int chunkZ = (Layout.BOSS_ARENA_ORIGIN.z() * 49 + 48) >> 4;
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
            var blood = content.rooms().get("saodg:fixed/rune_blood_hall"); var boss = content.rooms().get("saodg:boss/01_gilded_crown");
            var entry = new Layout.PlacedRoom(0, blood.id(), Layout.Kind.OUTPOST, new Cell(0, 0), 0, blood.shape(), blood.template().ports());
            var arena = new Layout.PlacedRoom(1, boss.id(), Layout.Kind.BOSS, Layout.BOSS_ARENA_ORIGIN, 0, boss.shape(), boss.template().ports());
            var layout = new Layout(17, content.hash(), List.of(entry, arena), List.of(new Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
            var record = new RunRecord(id, 1, List.of(first.getUUID(), second.getUUID()), layout, content, content.dungeons().get("saodg:ruins_01"), "trial");
            record.phase = RunPhase.SETTLING; var run = new InstanceService.RuntimeRun(record, layout, content); run.rewardUntil = server.getTickCount() + 400;
            runs.put(id, run); players.put(first.getUUID(), id); players.put(second.getUUID(), id);
            var center = RewardChestScene.center(run, arena);
            for (var at : BlockPos.betweenClosed(center.offset(-8, -1, -8), center.offset(8, 7, 8))) {
                restored.put(at.immutable(), level.getBlockState(at)); level.setBlock(at, (at.getY() == center.getY() - 1 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
            }
            run.rewardChest = RewardChestScene.place(service, run, level, RewardChestTier.TREASURED);
            var chest = (DungeonRewardChest) level.getEntity(run.rewardChestEntity); created.add(chest);
            helper.assertTrue(chest != null, "Inserted chest is visible after forced chunk warmup");
            helper.assertTrue(run.rewardChest.equals(center) && level.getBlockState(center).isAir() && chest.runId().equals(id), "Place a registered entity at the center without replacing the floor or placing a chest block");
            helper.assertTrue(chest.getBbWidth() == 3F && chest.getBbHeight() == DungeonRewardChest.HEIGHT && DungeonRewardChest.MODEL_SCALE == 3F,
                    "Display scale and case interaction bounds use three times the original size");
            helper.assertTrue(!chest.getType().canSerialize() && !chest.getType().canSummon() && chest.getAddEntityPacket() != null,
                    "Temporary entities synchronize through Forge but do not create saved or summonable orphan containers");
            var position = chest.position(); chest.move(net.minecraft.world.entity.MoverType.PISTON, new Vec3(10, 0, 0));
            helper.assertTrue(chest.position().equals(position) && !chest.hurt(level.damageSources().generic(), 100), "Pushing and attacking never move or destroy the box");
            for (var actor : actors) { actor.player().setGameMode(GameType.SURVIVAL); ExitPortalGameTest.teleport(service, actor.player(), level, center.offset(4, 0, 0)); }
            helper.assertTrue(!service.settlement().interact(foreign, chest), "Another team's real online player cannot open this chest");
            var forged = SaodgRegistries.REWARD_CHEST_ENTITY.get().create(level); forged.bind(id, RewardChestTier.TREASURED);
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
                try { helper.assertTrue(chest.tickCount - started >= 40 && !chest.open() && chest.tier() == RewardChestTier.TREASURED, "Forty-tick close keeps tier/identity; elapsed entity ticks=" + (chest.tickCount - started) + ", open=" + chest.open()); helper.succeed(); }
                finally { cleanup.run(); }
            });
        } catch (Exception | AssertionError error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Reward chest entity fixture failed", error); cleanup.run(); throw error; }
    }
}
