package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.gametest.*;
import java.util.UUID;

@GameTestHolder("saodg_nutrition")
@PrefixGameTestTemplate(false)
public final class DungeonNutritionGameTest {
    @GameTest(template = "empty", batch = "dungeon_nutrition", timeoutTicks = 3000)
    public static void fullFoodAllowsEatingAndEscapedEnemiesReturnWithoutDeathCredit(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        helper.getLevel().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(true, server);
        SaodgConfig.BLOCK_BUDGET.set(8192); SaodgConfig.CLEANUP_BLOCK_BUDGET.set(8192);
        SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2))); var player = actor.player();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.getFoodData().setFoodLevel(20);
        helper.assertTrue(!player.canEat(false), "Outside dungeon ordinary food remains blocked at full hunger");
        var lobby = runtime.createLobby(player, "trial"); runtime.confirm(player, lobby.revision(), true);
        var id = runtime.startLobby(player, lobby.revision(), 88413); var run = runtime.run(id);
        // Embedded peers have no real network connection tick to drive ServerPlayer.doTick.
        // Exercise the actual player lifecycle so food use, FoodData and Forge player-tick hooks all run.
        helper.onEachTick(() -> { if (!player.isRemoved()) { player.doTick(); } });
        var enemy = new LivingEntity[1]; var health = new float[1]; var room = new int[1];
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(run.record.phase == RunPhase.EXPLORING, "Waiting for actual admission"))
        .thenExecute(() -> {
            player.getFoodData().setFoodLevel(1); player.getFoodData().setSaturation(0); player.getFoodData().setExhaustion(4);
        }).thenIdle(2).thenExecute(() -> {
            helper.assertTrue(player.getFoodData().getFoodLevel() == 20 && player.getFoodData().getSaturationLevel() == 20,
                    "Server ticks replenish both hunger and saturation: food=" + player.getFoodData().getFoodLevel() + ", saturation=" + player.getFoodData().getSaturationLevel() + ", active=" + DungeonNutrition.active(player));
            player.setHealth(player.getMaxHealth() - 6); health[0] = player.getHealth();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, 2));
            var event = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
            InstanceEvents.interactItem(event); helper.assertTrue(!event.isCanceled(), "Food must pass item-use protection");
            var blocked = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, player.blockPosition(),
                    new net.minecraft.world.phys.BlockHitResult(player.position(), net.minecraft.core.Direction.UP, player.blockPosition(), false));
            InstanceEvents.interact(blocked);
            helper.assertTrue(blocked.isCanceled() && blocked.getCancellationResult() == InteractionResult.PASS,
                    "Looking at a protected block leaves normal food fallback available");
            UUID lock = UUID.randomUUID(); AssetGuard.lock(server, player.getUUID(), lock);
            try {
                var frozen = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND); InstanceEvents.interactItem(frozen);
                helper.assertTrue(frozen.isCanceled() && !player.canEat(false), "Pending asset transactions still block food use");
            } finally { AssetGuard.unlock(server, player.getUUID(), lock); }
            helper.assertTrue(player.canEat(false), "Dungeon mixin allows ordinary apples at full hunger");
            helper.assertTrue(player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND).consumesAction()
                    && player.isUsingItem(), "Actual game-mode item use starts eating");
        }).thenWaitUntil(() -> helper.assertTrue(player.getMainHandItem().getCount() == 1, "Normal eating completes and consumes exactly one apple"))
        .thenExecute(() -> {
            helper.assertTrue(player.getHealth() > health[0] && player.getFoodData().getFoodLevel() == 20, "Vanilla healing remains active with full food");
            player.stopUsingItem(); player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.POTION));
            var drink = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND); InstanceEvents.interactItem(drink);
            helper.assertTrue(!drink.isCanceled(), "Drinkable potions are allowed");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TNT));
            var tnt = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND); InstanceEvents.interactItem(tnt);
            helper.assertTrue(tnt.isCanceled(), "Unrelated unsafe items remain blocked");
            var first = run.layout.links().stream().filter(l -> l.a() == 0 || l.b() == 0).findFirst().orElseThrow();
            room[0] = first.a() == 0 ? first.b() : first.a();
            try { runtime.teleportToRoom(run, player, room[0]); } catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenWaitUntil(() -> {
            enemy[0] = run.record.managed.values().stream().filter(m -> m.room() == room[0] && m.required())
                    .map(m -> server.getLevel(InstanceServiceDimension.KEY).getEntity(m.id())).filter(e -> e instanceof LivingEntity)
                    .map(e -> (LivingEntity) e).findFirst().orElse(null);
            helper.assertTrue(enemy[0] != null, "Waiting for a genuine required enemy");
        }).thenExecute(() -> {
            var body = enemy[0]; body.setHealth(body.getMaxHealth() / 2); health[0] = body.getHealth();
            if (body instanceof Mob mob) { mob.setNoAi(true); }
            body.moveTo(player.getX(), player.getY(), player.getZ());
            var entrance = run.layout.rooms().get(0); var definition = run.snapshot.rooms().get(entrance.definitionId());
            var at = StructurePlacer.world(run.record.slot, entrance, definition, definition.arrival());
            body.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5);
        }).thenIdle(2).thenExecute(() -> {
            var body = enemy[0];
            helper.assertTrue(body.isAlive() && !body.isRemoved() && body.getHealth() == health[0], "Entrance recovery preserves the same enemy and its health");
            helper.assertTrue(runtime.encounters().roomAt(run, body.blockPosition()).index() == room[0], "Escaped enemy returns to its own room");
            helper.assertTrue(!run.record.confirmedEnemyDeaths.contains(body.getUUID()) && !run.record.completed.contains(room[0]), "Dragging into entrance never counts as a kill or clears the room");
            try { runtime.abort(id, "test_cleanup"); } catch (Exception error) { throw new GameTestAssertException(error.toString()); }
        }).thenWaitUntil(() -> helper.assertTrue(runtime.run(id) == null, "Waiting for return and cleanup"))
        .thenExecute(() -> {
            player.getFoodData().setFoodLevel(20); helper.assertTrue(!player.canEat(false), "Normal full-hunger rules resume after return");
            server.getPlayerList().remove(player); actor.channel().finishAndReleaseAll();
        }).thenSucceed();
    }
}
