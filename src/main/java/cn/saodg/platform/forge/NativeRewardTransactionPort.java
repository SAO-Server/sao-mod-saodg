package cn.saodg.platform.forge;

import cn.saodg.api.RewardTransactionPort;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RewardCodec;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Standalone zero-currency transaction. It never reads or writes SAO wallet balances. */
public class NativeRewardTransactionPort implements RewardTransactionPort {
    private final PlayerSaveBarrier saves;
    public NativeRewardTransactionPort(PlayerSaveBarrier saves) { this.saves = saves; }
    @Override public String id() { return "saodg:native"; }
    @Override public boolean supportsBoundMaterials() { return true; }

    public static CompoundTag dungeonData(ServerPlayer player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
    }
    protected static void putDungeonData(ServerPlayer player, CompoundTag dungeon) {
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        persisted.put("saodg", dungeon); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
    @Override
    public Receipt receipt(ServerPlayer player, RewardOperation operation) {
        if (!wellFormed(player)) { return Receipt.CONFLICT; }
        CompoundTag receipts = dungeonData(player).getCompound("reward_receipts"); String key = operation.id().toString();
        if (!receipts.contains(key)) { return Receipt.NONE; }
        if (!receipts.contains(key, Tag.TAG_COMPOUND)) { return Receipt.CONFLICT; }
        return matches(receipts.getCompound(key), operation) ? Receipt.MATCH : Receipt.CONFLICT;
    }

    @Override
    public Plan prepare(ServerPlayer player, RewardOperation operation) throws Exception {
        if (!operation.playerId().equals(player.getUUID())) { throw new IllegalStateException("saodg.reward.not_owner"); }
        if (!operation.transactionPort().equals(id())) { throw new IllegalStateException("saodg.reward.adapter_unavailable"); }
        if (!wellFormed(player)) { throw new IllegalStateException("saodg.reward.conflict"); }
        if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
        CompoundTag extraBefore = extraCurrent(player).copy();
        CompoundTag extraAfter = extraAfter(player, operation.payload(), extraBefore.copy());
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
            throw new IllegalStateException("saodg.reward.close_container");
        }
        CompoundTag oldDungeon = dungeonData(player).copy(); CompoundTag receipts = oldDungeon.getCompound("reward_receipts");
        if (receipts.getAllKeys().size() >= 4096 && !receipts.contains(operation.id().toString())) { throw new IllegalStateException("saodg.reward.receipt_capacity"); }
        CompoundTag progress = oldDungeon.getCompound("progress").copy();
        if (progress.contains("dungeon_xp") && !progress.contains("dungeon_xp", Tag.TAG_LONG)) { throw new IllegalStateException("saodg.reward.conflict"); }
        long xp = progress.getLong("dungeon_xp"); if (xp < 0) { throw new IllegalStateException("saodg.reward.conflict"); }
        long afterXp = Math.addExact(xp, operation.payload().dungeonXp());
        Inventory staged = new Inventory(player);
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) { staged.setItem(i, player.getInventory().getItem(i).copy()); }
        java.util.List<ItemStack> grants = new java.util.ArrayList<>();
        for (RewardPayload.Item item : operation.payload().items()) {
            ItemStack reward = BoundMaterialPolicy.reward(item, player.getUUID()); reward.setCount(item.count()); grants.add(reward);
        }
        int beforeLevel = cn.saodg.domain.progression.DungeonLevel.of(xp).level();
        int afterLevel = cn.saodg.domain.progression.DungeonLevel.of(afterXp).level();
        for (int level = beforeLevel + 1; level <= afterLevel; level++) {
            ItemStack memento = new ItemStack(SaodgRegistries.LEVEL_MEMENTO.get());
            memento.setHoverName(net.minecraft.network.chat.Component.translatable("item.saodg.level_memento.level", level));
            memento.getOrCreateTag().putInt("saodg_dungeon_level", level);
            memento.getOrCreateTag().putUUID("saodg_owner", player.getUUID()); grants.add(memento);
        }
        for (ItemStack reward : grants) {
            int remaining = reward.getCount();
            for (int i = 0; i < 36 && remaining > 0; i++) {
                ItemStack existing = staged.items.get(i);
                if (!existing.isEmpty() && ItemStack.isSameItemSameTags(existing, reward)) {
                    int space = Math.max(0, Math.min(existing.getMaxStackSize(), staged.getMaxStackSize()) - existing.getCount());
                    int moved = Math.min(space, remaining); existing.grow(moved); remaining -= moved;
                }
            }
            for (int i = 0; i < 36 && remaining > 0; i++) {
                if (staged.items.get(i).isEmpty()) {
                    int moved = Math.min(remaining, Math.min(reward.getMaxStackSize(), staged.getMaxStackSize()));
                    if (moved < 1) { throw new IllegalStateException("saodg.reward.invalid_item"); }
                    ItemStack stack = reward.copy(); stack.setCount(moved); staged.items.set(i, stack); remaining -= moved;
                }
            }
            if (remaining > 0) { throw new IllegalStateException("saodg.reward.inventory_full"); }
        }
        String beforeHash = assetHash(player.getInventory().save(new ListTag()), progress, extraBefore);
        progress.putLong("dungeon_xp", afterXp); progress.putInt("level", cn.saodg.domain.progression.DungeonLevel.of(afterXp).level());
        CompoundTag receipt = new CompoundTag(); receipt.putInt("schema", 1); receipt.putUUID("operation", operation.id());
        receipt.putUUID("run", operation.runId()); receipt.putUUID("player", player.getUUID()); receipt.putUUID("commit", UUID.randomUUID());
        receipt.putString("hash", operation.payload().hash()); receipt.putString("choice", operation.selected()); receipt.putString("version", operation.payload().version());
        receipt.putString("state", "APPLIED_UNCONFIRMED"); receipt.putString("asset_hash", assetHash(staged.save(new ListTag()), progress, extraAfter));
        receipt.putString("port", operation.transactionPort());
        if (!extraAfter.isEmpty()) { receipt.put("extra_after", extraAfter.copy()); }
        CompoundTag afterDungeon = oldDungeon.copy(); afterDungeon.put("progress", progress);
        CompoundTag afterReceipts = receipts.copy(); afterReceipts.put(operation.id().toString(), receipt); afterDungeon.put("reward_receipts", afterReceipts);
        return () -> {
            if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
            if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) {
                throw new IllegalStateException("saodg.reward.close_container");
            }
            if (!beforeHash.equals(assetHash(player.getInventory().save(new ListTag()), dungeonData(player).getCompound("progress"), extraCurrent(player)))
                    || !oldDungeon.equals(dungeonData(player))
                    || receipt(player, operation) != Receipt.NONE) { throw new IllegalStateException("saodg.reward.conflict"); }
            commitAssets(player, staged.items.stream().map(ItemStack::copy).toList(), afterDungeon.copy(), extraBefore.copy(), extraAfter.copy());
            if (receipt(player, operation) != Receipt.MATCH || !receipt.getString("asset_hash").equals(
                    assetHash(player.getInventory().save(new ListTag()), dungeonData(player).getCompound("progress"), extraCurrent(player)))) {
                throw new IllegalStateException("saodg.reward.conflict");
            }
        };
    }

    @Override
    public Confirmation saveAndConfirm(ServerPlayer player, RewardOperation operation) throws Exception {
        if (receipt(player, operation) != Receipt.MATCH) { return Confirmation.CONFLICT; }
        CompoundTag memory = dungeonData(player).getCompound("reward_receipts").getCompound(operation.id().toString());
        if (!memory.getString("asset_hash").equals(assetHash(player.getInventory().save(new ListTag()), dungeonData(player).getCompound("progress"), extraCurrent(player)))) {
            return Confirmation.CONFLICT;
        }
        saves.save(player);
        CompoundTag disk = saves.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { return Confirmation.UNCONFIRMED; }
        CompoundTag data = disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
        CompoundTag savedReceipt = data.getCompound("reward_receipts").getCompound(operation.id().toString());
        if (!matches(savedReceipt, operation) || !savedReceipt.equals(memory)) { return Confirmation.UNCONFIRMED; }
        if (!savedReceipt.getString("asset_hash").equals(assetHash(disk.getList("Inventory", Tag.TAG_COMPOUND), data.getCompound("progress"), extraDisk(disk)))) {
            return Confirmation.CONFLICT;
        }
        return Confirmation.CONFIRMED;
    }
    @Override
    public boolean canReplayAbsentReceipt(ServerPlayer player, RewardOperation operation) throws Exception {
        if (receipt(player, operation) != Receipt.NONE) { return false; }
        CompoundTag disk = saves.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { return false; }
        CompoundTag data = disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg");
        if (data.contains("reward_receipts") && !data.contains("reward_receipts", Tag.TAG_COMPOUND)) { return false; }
        if (data.getCompound("reward_receipts").contains(operation.id().toString())) { return false; }
        return assetHash(disk.getList("Inventory", Tag.TAG_COMPOUND), data.getCompound("progress"), extraDisk(disk))
                .equals(assetHash(player.getInventory().save(new ListTag()), dungeonData(player).getCompound("progress"), extraCurrent(player)));
    }
    private static boolean wellFormed(ServerPlayer player) {
        CompoundTag raw = player.getPersistentData();
        if (raw.contains(Player.PERSISTED_NBT_TAG) && !raw.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { return false; }
        CompoundTag persisted = raw.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { return false; }
        CompoundTag data = persisted.getCompound("saodg");
        return (!data.contains("progress") || data.contains("progress", Tag.TAG_COMPOUND))
                && (!data.contains("reward_receipts") || data.contains("reward_receipts", Tag.TAG_COMPOUND));
    }

    private static boolean matches(CompoundTag receipt, RewardOperation operation) {
        return receipt.getInt("schema") == 1 && receipt.hasUUID("operation") && receipt.getUUID("operation").equals(operation.id())
                && receipt.hasUUID("run") && receipt.getUUID("run").equals(operation.runId()) && receipt.hasUUID("player")
                && receipt.getUUID("player").equals(operation.playerId()) && receipt.hasUUID("commit")
                && receipt.getString("hash").equals(operation.payload().hash()) && receipt.getString("choice").equals(operation.selected())
                && receipt.getString("version").equals(operation.payload().version()) && receipt.getString("state").equals("APPLIED_UNCONFIRMED")
                && (receipt.contains("port") ? receipt.getString("port").equals(operation.transactionPort()) : operation.transactionPort().equals("saodg:native"))
                && receipt.getString("asset_hash").matches("[0-9a-f]{64}");
    }
    protected CompoundTag extraCurrent(ServerPlayer player) { return new CompoundTag(); }
    protected CompoundTag extraAfter(ServerPlayer player, RewardPayload payload, CompoundTag before) {
        if (payload.kolDelta() != 0) { throw new IllegalStateException("saodg.reward.wallet_unavailable"); } return new CompoundTag();
    }
    protected CompoundTag extraDisk(CompoundTag playerFile) { return new CompoundTag(); }
    protected void commitAssets(ServerPlayer player, java.util.List<ItemStack> main, CompoundTag dungeon, CompoundTag before, CompoundTag after) throws Exception {
        for (int i = 0; i < 36; i++) { player.getInventory().items.set(i, main.get(i).copy()); }
        putDungeonData(player, dungeon); player.getInventory().setChanged();
    }
    private static String assetHash(ListTag inventory, CompoundTag progress, CompoundTag extra) {
        CompoundTag assets = new CompoundTag(); assets.put("inventory", inventory); assets.put("progress", progress);
        if (!extra.isEmpty()) { assets.put("extra", extra); }
        return RewardPayload.sha256(RewardCodec.canonical(assets));
    }
}
