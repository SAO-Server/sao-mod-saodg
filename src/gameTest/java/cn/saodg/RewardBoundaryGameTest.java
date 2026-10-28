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
    public static void nativeExperienceScopesTemporaryVanillaEnemiesWithoutTrustingForgedMarkers(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var dungeon = Objects.requireNonNull(server.getLevel(cn.saodg.platform.forge.InstanceServiceDimension.KEY));
        var vanilla = Objects.requireNonNull(net.minecraft.world.entity.EntityType.ZOMBIE.create(dungeon));
        var wild = Objects.requireNonNull(net.minecraft.world.entity.EntityType.ZOMBIE.create(helper.getLevel()));
        var forged = new CompoundTag(); forged.putUUID("run_id", UUID.randomUUID()); forged.putInt("schema", 1); wild.getPersistentData().put("saodg", forged);
        var inDungeon = new net.minecraftforge.event.entity.living.LivingDeathEvent(vanilla, dungeon.damageSources().generic());
        var outside = new net.minecraftforge.event.entity.living.LivingDeathEvent(wild, helper.getLevel().damageSources().generic());
        helper.assertTrue(cn.saodg.integration.sao.SaoExperienceHooks.scoped(inDungeon), "Temporary vanilla enemies in the dungeon cannot bypass deferred native XP");
        helper.assertTrue(!cn.saodg.integration.sao.SaoExperienceHooks.scoped(outside), "Forged NBT cannot suppress ordinary-world native XP");
        var player = new ServerPlayer(server, dungeon, new GameProfile(UUID.randomUUID(), "xp_scope_boundary"));
        // There is deliberately no SAO owner in this isolated suite. Incorrect fallthrough would try to load it.
        cn.saodg.integration.sao.SaoExperienceHooks.nativeAward(player, 1, inDungeon);
        var record = new cn.saodg.infrastructure.persistence.NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                vanilla.getUUID(), UUID.randomUUID(), player.getUUID(), 1, "minecraft:zombie", "saodg:fixture_owner", "temporary zombie");
        var decoded = cn.saodg.infrastructure.persistence.NativeExperienceRecord.load(record.save());
        helper.assertTrue(decoded.type.equals("minecraft:zombie") && decoded.fingerprint.equals(record.fingerprint), "Sealed vanilla kill type and identity must survive journal roundtrip");
        boolean rejected = false;
        try { new cn.saodg.infrastructure.persistence.NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), player.getUUID(), 1, "minecraft:cow", "saodg:fixture_owner", "unregistered type"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        helper.assertTrue(rejected, "The temporary type allowance must not admit arbitrary vanilla mobs"); helper.succeed();
    }
    @GameTest(template = "empty")
    public static void wrongRecipientsCannotReadSavePruneOrApplyReturnAndNativeExperience(GameTestHelper helper) throws Exception {
        var player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(UUID.randomUUID(), "wrong_recipient"));
        var barrier = new PlayerSaveBarrier() {
            @Override public void save(ServerPlayer ignored) { throw new AssertionError("Wrong recipient must never save"); }
            @Override public CompoundTag read(UUID ignored) { throw new AssertionError("Wrong recipient must never read disk"); }
        };
        var returns = new cn.saodg.platform.forge.NativeItemReturnPort(barrier);
        var recipient = UUID.randomUUID(); var item = new ItemStack(Items.ARROW).save(new CompoundTag());
        var returned = new cn.saodg.infrastructure.persistence.ItemReturnRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), recipient, recipient, "minecraft:arrow", "0".repeat(64), item, "");
        for (RewardTransactionPort.Plan action : List.<RewardTransactionPort.Plan>of(() -> returns.prepare(player, returned),
                () -> returns.receipt(player, returned), () -> returns.receiptTag(player, returned), () -> returns.freshBefore(player, returned),
                () -> returns.saveAndConfirm(player, returned), () -> returns.pruneConfirmedReceipt(player, returned))) {
            rejects(helper, action, "saodg.reward.not_owner");
        }
        var xp = new cn.saodg.integration.sao.SaoExperiencePort(barrier);
        var entry = new cn.saodg.infrastructure.persistence.NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), recipient, 1, "saodg:ruins_enemy", "saodg:fixture_owner", "fixture");
        var plan = new cn.saodg.api.NativeExperiencePort.Plan(new CompoundTag(), "0".repeat(64), 1);
        for (RewardTransactionPort.Plan action : List.<RewardTransactionPort.Plan>of(() -> xp.prepare(player, entry), () -> xp.apply(player, entry),
                () -> xp.receipt(player, entry), () -> xp.receiptTag(player, entry), () -> xp.saveBaseline(player, entry, plan),
                () -> xp.saveAndConfirm(player, entry), () -> xp.freshBefore(player, entry), () -> xp.prune(player, entry))) {
            rejects(helper, action, "saodg.reward.not_owner");
        }
        helper.assertTrue(player.getInventory().isEmpty() && NativeRewardTransactionPort.dungeonData(player).isEmpty(), "Rejected calls cannot create assets or receipts");
        helper.succeed();
    }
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
