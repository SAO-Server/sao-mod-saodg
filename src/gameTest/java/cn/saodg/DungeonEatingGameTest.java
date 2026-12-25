package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.InstanceEvents;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.gametest.*;

/**
 * Locks the reverted nutrition rules: dungeon members keep ordinary vanilla hunger and eating.
 * Food is usable whenever vanilla allows it, protected scenery still blocks block interaction,
 * and the dungeon never refills food or bypasses the full-hunger check.
 */
@GameTestHolder("saodg_eating")
@PrefixGameTestTemplate(false)
public final class DungeonEatingGameTest {
    @GameTest(template = "empty", batch = "eating_rules", timeoutTicks = 3000)
    public static void dungeonKeepsVanillaHungerAndEating(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        int previousBlockBudget = SaodgConfig.BLOCK_BUDGET.get();
        int previousCleanupBudget = SaodgConfig.CLEANUP_BLOCK_BUDGET.get();
        boolean previousUnrestricted = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        boolean previousRewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        SaodgConfig.BLOCK_BUDGET.set(8192); SaodgConfig.CLEANUP_BLOCK_BUDGET.set(8192);
        SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var player = actor.player();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var food = player.getFoodData();
        food.setFoodLevel(20); food.setSaturation(20);
        helper.assertTrue(!player.canEat(false), "Outside the dungeon vanilla full hunger already blocks food");

        var lobby = runtime.createLobby(player, "trial"); runtime.confirm(player, lobby.revision(), true);
        var id = runtime.startLobby(player, lobby.revision(), 88413); var run = runtime.run(id);
        // Embedded peers have no network connection tick; drive the real player lifecycle for food use.
        helper.onEachTick(() -> { if (!player.isRemoved()) { player.doTick(); } });

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(run.record.phase == RunPhase.EXPLORING, "Waiting for actual admission"))
                .thenExecute(() -> {
                    food.setFoodLevel(6); food.setSaturation(0); food.setExhaustion(0);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(food.getFoodLevel() == 6 && food.getSaturationLevel() < 20,
                            "Dungeon ticks must not refill hunger or saturation: food=" + food.getFoodLevel()
                                    + ", saturation=" + food.getSaturationLevel());
                    helper.assertTrue(player.canEat(false), "Vanilla still allows eating while hunger is not full");
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, 2));
                    var use = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
                    InstanceEvents.interactItem(use);
                    helper.assertTrue(!use.isCanceled(), "Food right-click is not blocked by dungeon item protection");
                    helper.assertTrue(player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND).consumesAction()
                            && player.isUsingItem(), "The actual game-mode item use starts eating");
                })
                .thenWaitUntil(() -> helper.assertTrue(player.getMainHandItem().getCount() == 1, "Eating completes and consumes exactly one apple"))
                .thenExecute(() -> {
                    player.stopUsingItem();
                    helper.assertTrue(food.getFoodLevel() >= 9 && food.getFoodLevel() < 20,
                            "Vanilla food restoration applies without a dungeon top-up: food=" + food.getFoodLevel());
                    food.setFoodLevel(20); food.setSaturation(20);
                    helper.assertTrue(!player.canEat(false), "Full hunger inside the dungeon keeps the vanilla eating restriction");
                    var blockedUse = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
                    InstanceEvents.interactItem(blockedUse);
                    helper.assertTrue(!blockedUse.isCanceled(), "Food items still pass item protection at full hunger");
                    helper.assertTrue(!player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND).consumesAction()
                            && !player.isUsingItem(), "Vanilla refuses to start eating at full hunger");
                    var sceneryPos = player.blockPosition().offset(0, 6, 0);
                    var scenery = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, sceneryPos,
                            new BlockHitResult(player.position(), Direction.UP, sceneryPos, false));
                    InstanceEvents.interact(scenery);
                    helper.assertTrue(scenery.isCanceled() && scenery.getCancellationResult() == InteractionResult.PASS,
                            "Protected scenery stays canceled while unconsumed food clicks fall back to vanilla item use");
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TNT));
                    var tnt = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
                    InstanceEvents.interactItem(tnt);
                    helper.assertTrue(tnt.isCanceled(), "Non-food unsafe items remain blocked");
                    // Forge defaults a canceled interact to PASS (the pre-existing behavior); ranged and other
                    // item use keep routing through interactItem, so the block protection must not rely on FAIL.
                    var tntBlock = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, sceneryPos,
                            new BlockHitResult(player.position(), Direction.UP, sceneryPos, false));
                    InstanceEvents.interact(tntBlock);
                    helper.assertTrue(tntBlock.isCanceled() && tntBlock.getCancellationResult() == InteractionResult.PASS,
                            "Protected blocks stay canceled for any held item");
                    player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    try { runtime.abort(id, "test_cleanup"); } catch (Exception error) { throw new GameTestAssertException(error.toString()); }
                })
                .thenWaitUntil(() -> helper.assertTrue(runtime.run(id) == null, "Waiting for return and cleanup"))
                .thenExecute(() -> {
                    helper.assertTrue(!InstanceServiceDimension.isDungeon(player.level().dimension()),
                            "Player returned to the original world");
                    helper.assertTrue(food.getFoodLevel() <= 20, "Ordinary hunger state is preserved after returning");
                    helper.assertTrue(!player.canEat(false), "Vanilla full-hunger rules resume after return");
                    SaodgConfig.BLOCK_BUDGET.set(previousBlockBudget);
                    SaodgConfig.CLEANUP_BLOCK_BUDGET.set(previousCleanupBudget);
                    SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(previousUnrestricted);
                    SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(previousRewards);
                    server.getPlayerList().remove(player); actor.channel().finishAndReleaseAll();
                })
                .thenSucceed();
    }

    private DungeonEatingGameTest() {}
}