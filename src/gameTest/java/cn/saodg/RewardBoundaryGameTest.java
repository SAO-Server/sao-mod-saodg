package cn.saodg;

import cn.saodg.api.RewardTransactionPort;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;

@GameTestHolder("saodg_reward_boundary")
@PrefixGameTestTemplate(false)
public final class RewardBoundaryGameTest {
    @GameTest(template = "empty")
    public static void itemReturnCannotOverwriteNewRewardReceiptOrCommitThroughMenus(GameTestHelper helper) throws Exception {
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(UUID.randomUUID(), "return_boundary"));
        var barrier = new PlayerSaveBarrier() {
            @Override public void save(ServerPlayer ignored) { throw new AssertionError("This memory-only boundary test must not save"); }
            @Override public CompoundTag read(UUID ignored) { throw new AssertionError("This memory-only boundary test must not read files"); }
        };
        var returns = new cn.saodg.platform.forge.NativeItemReturnPort(barrier);
        var payload = new ItemStack(Items.ARROW).save(new CompoundTag());
        var entry = new cn.saodg.infrastructure.persistence.ItemReturnRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), player.getUUID(), player.getUUID(), "minecraft:arrow", "0".repeat(64), payload, "");
        var plan = returns.prepare(player, entry);
        player.containerMenu = ChestMenu.threeRows(123, player.getInventory());
        rejects(helper, () -> plan.apply().run(), "saodg.reward.close_container"); player.containerMenu = player.inventoryMenu;
        player.inventoryMenu.setCarried(new ItemStack(Items.DIAMOND));
        rejects(helper, () -> plan.apply().run(), "saodg.reward.close_container"); player.inventoryMenu.setCarried(ItemStack.EMPTY);
        var rewards = new NativeRewardTransactionPort(barrier); var reward = operation(player); rewards.prepare(player, reward).apply();
        rejects(helper, () -> plan.apply().run(), "saodg.item_return.conflict");
        helper.assertTrue(player.getInventory().countItem(Items.ARROW) == 0 && rewards.receipt(player, reward) == RewardTransactionPort.Receipt.MATCH,
                "A stale return plan must not erase the intervening reward receipt or issue an item");
        var fresh = returns.prepare(player, entry); fresh.apply().run();
        helper.assertTrue(player.getInventory().countItem(Items.ARROW) == 1
                && returns.receipt(player, entry) == cn.saodg.platform.forge.NativeItemReturnPort.Receipt.MATCH
                && rewards.receipt(player, reward) == RewardTransactionPort.Receipt.MATCH, "Fresh return preserves the reward receipt and returns exactly one original item");
        rejects(helper, () -> fresh.apply().run(), "saodg.item_return.conflict"); helper.succeed();
    }
    @GameTest(template = "empty")
    public static void stagedCommitRejectsChangedMenusUseAndOtherReceipts(GameTestHelper helper) throws Exception {
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(UUID.randomUUID(), "reward_boundary"));
        var port = new NativeRewardTransactionPort(new PlayerSaveBarrier() {
            @Override public void save(ServerPlayer ignored) { throw new AssertionError("Preflight rejection cannot save assets"); }
            @Override public CompoundTag read(UUID ignored) { throw new AssertionError("Preflight rejection cannot read files"); }
        });
        // A baseline with initialized zero XP makes two zero-value plans economically identical.
        var progress = new CompoundTag(); progress.putLong("dungeon_xp", 0); progress.putInt("level", 1);
        var dungeon = new CompoundTag(); dungeon.put("progress", progress); var persisted = new CompoundTag(); persisted.put("saodg", dungeon);
        player.getPersistentData().put("PlayerPersisted", persisted);
        var operation = operation(player); var plan = port.prepare(player, operation);
        player.containerMenu = ChestMenu.threeRows(123, player.getInventory());
        rejects(helper, plan::apply, "saodg.reward.close_container"); player.containerMenu = player.inventoryMenu;
        player.inventoryMenu.setCarried(new ItemStack(Items.DIAMOND));
        rejects(helper, plan::apply, "saodg.reward.close_container");
        helper.assertTrue(player.inventoryMenu.getCarried().is(Items.DIAMOND), "A rejected commit preserves the cursor stack");
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        var second = operation(player); var secondPlan = port.prepare(player, second); plan.apply();
        rejects(helper, secondPlan::apply, "saodg.reward.conflict");
        helper.assertTrue(port.receipt(player, operation) == RewardTransactionPort.Receipt.MATCH
                && port.receipt(player, second) == RewardTransactionPort.Receipt.NONE, "An earlier zero-value receipt cannot be overwritten by a stale plan");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
        var usingOperation = operation(player); var usingPlan = port.prepare(player, usingOperation);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        helper.assertTrue(player.isUsingItem(), "The test must actually begin using the apple after prepare");
        rejects(helper, usingPlan::apply, "saodg.reward.finish_item_use"); player.stopUsingItem();
        usingPlan.apply();
        helper.assertTrue(port.receipt(player, usingOperation) == RewardTransactionPort.Receipt.MATCH
                && player.getMainHandItem().is(Items.APPLE), "Unchanged plans can still apply once after closing the transient interaction");
        helper.succeed();
    }
    private static RewardOperation operation(ServerPlayer player) {
        var payload = new RewardPayload("boundary-v1", "test", List.of(), 0, 0);
        return new RewardOperation(UUID.randomUUID(), UUID.randomUUID(), player.getUUID(), RewardOperation.Kind.BASE,
                Map.of("test", payload), RewardOperation.State.INTENT, "test", 1);
    }
    private static void rejects(GameTestHelper helper, RewardTransactionPort.Plan plan, String expected) throws Exception {
        try { plan.apply(); } catch (IllegalStateException error) { helper.assertTrue(expected.equals(error.getMessage()), "Expected precise rejection: " + expected); return; }
        throw new AssertionError("Unsafe staged plan unexpectedly applied: " + expected);
    }
}
