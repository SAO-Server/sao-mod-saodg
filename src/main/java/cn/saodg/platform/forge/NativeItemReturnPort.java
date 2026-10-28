package cn.saodg.platform.forge;

import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.ItemReturnRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RewardCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Returns a sealed existing item. No currency, dungeon XP, level or reward fact is changed. */
public final class NativeItemReturnPort {
    public enum Receipt { NONE, MATCH, CONFLICT }
    public enum Confirmation { CONFIRMED, UNCONFIRMED, CONFLICT }
    public record Plan(String before, String after, Runnable apply) {}
    private final PlayerSaveBarrier saves;
    public NativeItemReturnPort(PlayerSaveBarrier saves) { this.saves = saves; }
    private static void requireRecipient(ServerPlayer player, ItemReturnRecord entry) {
        if (!player.getUUID().equals(entry.recipient)) { throw new IllegalStateException("saodg.reward.not_owner"); }
    }
    public static String inventoryHash(ListTag inventory) { return RewardPayload.sha256(RewardCodec.canonical(inventory)); }
    public static String inventoryHash(ServerPlayer player) { return inventoryHash(player.getInventory().save(new ListTag())); }
    private static CompoundTag data(ServerPlayer player) {
        var root = player.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG) && !root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.item_return.conflict"); }
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.item_return.conflict"); }
        var data = persisted.getCompound("saodg");
        if (data.contains("item_return_receipts") && !data.contains("item_return_receipts", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.item_return.conflict"); }
        return data;
    }
    private static void put(ServerPlayer player, CompoundTag data) {
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG); persisted.put("saodg", data); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
    private static boolean matches(CompoundTag receipt, ItemReturnRecord entry) {
        return receipt.getInt("schema") == 1 && receipt.hasUUID("id") && receipt.getUUID("id").equals(entry.id) && receipt.hasUUID("commit") && receipt.getUUID("commit").equals(entry.commit)
                && receipt.getString("fingerprint").equals(entry.fingerprint) && ItemReturnRecord.hash(receipt.getString("before")) && ItemReturnRecord.hash(receipt.getString("after"));
    }
    public CompoundTag receiptTag(ServerPlayer player, ItemReturnRecord entry) { requireRecipient(player, entry); return data(player).getCompound("item_return_receipts").getCompound(entry.id.toString()).copy(); }
    public Receipt receipt(ServerPlayer player, ItemReturnRecord entry) {
        requireRecipient(player, entry);
        var receipts = data(player).getCompound("item_return_receipts");
        if (!receipts.contains(entry.id.toString())) { return Receipt.NONE; }
        return receipts.contains(entry.id.toString(), Tag.TAG_COMPOUND) && matches(receipts.getCompound(entry.id.toString()), entry) ? Receipt.MATCH : Receipt.CONFLICT;
    }
    private static String unit(ItemStack item) { var copy = item.copy(); copy.setCount(1); return RewardPayload.sha256(RewardCodec.canonical(copy.save(new CompoundTag()))); }
    public Plan prepare(ServerPlayer player, ItemReturnRecord entry) {
        requireRecipient(player, entry);
        if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { throw new IllegalStateException("saodg.reward.close_container"); }
        CompoundTag payload = entry.item(); ItemReturnRecord.validatePayload(payload, entry.itemHash);
        ItemStack item = ItemStack.of(payload.copy());
        if (item.isEmpty() || item.getCount() != 1 || !item.save(new CompoundTag()).equals(payload)) { throw new IllegalStateException("saodg.item_return.payload_unavailable"); }
        var old = data(player).copy(); var receipts = old.getCompound("item_return_receipts");
        if (receipts.getAllKeys().size() >= 4096) { throw new IllegalStateException("saodg.reward.receipt_capacity"); }
        String before = inventoryHash(player); Inventory staged = new Inventory(player);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) { staged.setItem(slot, player.getInventory().getItem(slot).copy()); }
        int destination = -1;
        for (int slot = 0; slot < 36; slot++) {
            var existing = staged.items.get(slot);
            if (!existing.isEmpty() && existing.getCount() < Math.min(existing.getMaxStackSize(), staged.getMaxStackSize()) && unit(existing).equals(unit(item))) { destination = slot; break; }
        }
        if (destination >= 0) { staged.items.get(destination).grow(1); }
        else {
            for (int slot = 0; slot < 36; slot++) { if (staged.items.get(slot).isEmpty()) { destination = slot; staged.items.set(slot, item.copy()); break; } }
            if (destination < 0) { throw new IllegalStateException("saodg.reward.inventory_full"); }
        }
        String after = inventoryHash(staged.save(new ListTag()));
        CompoundTag receipt = new CompoundTag(); receipt.putInt("schema", 1); receipt.putUUID("id", entry.id); receipt.putUUID("commit", entry.commit);
        receipt.putString("fingerprint", entry.fingerprint); receipt.putString("before", before); receipt.putString("after", after);
        var nextReceipts = receipts.copy(); nextReceipts.put(entry.id.toString(), receipt); var next = old.copy(); next.put("item_return_receipts", nextReceipts);
        return new Plan(before, after, () -> {
            if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
            if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { throw new IllegalStateException("saodg.reward.close_container"); }
            if (!before.equals(inventoryHash(player)) || !old.equals(data(player)) || receipt(player, entry) != Receipt.NONE) { throw new IllegalStateException("saodg.item_return.conflict"); }
            for (int slot = 0; slot < 36; slot++) { player.getInventory().items.set(slot, staged.items.get(slot).copy()); }
            put(player, next.copy()); player.getInventory().setChanged();
            if (receipt(player, entry) != Receipt.MATCH || !after.equals(inventoryHash(player))) { throw new IllegalStateException("saodg.item_return.conflict"); }
        });
    }
    public boolean freshBefore(ServerPlayer player, ItemReturnRecord entry) throws Exception {
        requireRecipient(player, entry);
        var disk = saves.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { return false; }
        var receipts = disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").getCompound("item_return_receipts");
        return !receipts.contains(entry.id.toString()) && entry.beforeHash.equals(inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND))) && entry.beforeHash.equals(inventoryHash(player));
    }
    public boolean saveBaseline(ServerPlayer player, String before) throws Exception {
        saves.save(player); var disk = saves.read(player.getUUID());
        return disk != null && disk.hasUUID("UUID") && disk.getUUID("UUID").equals(player.getUUID()) && before.equals(inventoryHash(player))
                && before.equals(inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)));
    }
    public Confirmation saveAndConfirm(ServerPlayer player, ItemReturnRecord entry) throws Exception {
        var memory = receiptTag(player, entry);
        if (!matches(memory, entry) || !entry.beforeHash.equals(memory.getString("before")) || !entry.afterHash.equals(memory.getString("after"))
                || !entry.afterHash.equals(inventoryHash(player))) { return Confirmation.CONFLICT; }
        saves.save(player); var disk = saves.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { return Confirmation.UNCONFIRMED; }
        var saved = disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").getCompound("item_return_receipts").getCompound(entry.id.toString());
        return memory.equals(saved) && entry.afterHash.equals(inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND))) && entry.afterHash.equals(inventoryHash(player)) ? Confirmation.CONFIRMED : Confirmation.UNCONFIRMED;
    }
    /** World CONFIRMED is already durable; removing a receipt cannot authorize replay. */
    public void pruneConfirmedReceipt(ServerPlayer player, ItemReturnRecord entry) throws Exception {
        if (receipt(player, entry) != Receipt.MATCH) { return; }
        var current = data(player).copy(); var receipts = current.getCompound("item_return_receipts").copy(); receipts.remove(entry.id.toString());
        if (receipts.isEmpty()) { current.remove("item_return_receipts"); } else { current.put("item_return_receipts", receipts); }
        put(player, current); saves.save(player);
    }
}
