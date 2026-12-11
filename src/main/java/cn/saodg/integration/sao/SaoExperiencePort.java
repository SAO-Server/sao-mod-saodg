package cn.saodg.integration.sao;

import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.api.NativeExperiencePort;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.platform.forge.NativeItemReturnPort;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Applies Core profile XP and verifies the journaled award against the actual player save. */
public final class SaoExperiencePort implements NativeExperiencePort {
    private static final String OWNER = "saodg:sao_core_xp_v1";
    private final PlayerSaveBarrier saves;

    public SaoExperiencePort(PlayerSaveBarrier saves) {
        this.saves = saves;
    }

    public boolean available() { return SaoCoreApiBridge.isLoaded(); }
    public String id() { return available() ? OWNER : ""; }
    private static boolean active(ServerPlayer player) { return player.server.isSameThread() && player.server.getPlayerList().getPlayer(player.getUUID()) == player && !player.hasDisconnected(); }
    private void initialize(ServerPlayer player) {
        if (!available() || !active(player)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
        liveProjection(player);
    }
    public String readiness(ServerPlayer player) {
        if (cn.saodg.platform.forge.AssetGuard.frozen(player)) { return "saodg.native_xp.unconfirmed"; }
        try { initialize(player); return ""; }
        catch (RuntimeException error) { return error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : "saodg.native_xp.owner_unavailable"; }
    }
    private static CompoundTag compound(CompoundTag tag, String key) {
        if (tag.contains(key) && !tag.contains(key, Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        return tag.getCompound(key);
    }
    private static CompoundTag own(ServerPlayer player) { return compound(compound(player.getPersistentData(), Player.PERSISTED_NBT_TAG), "saodg"); }
    private static void putOwn(ServerPlayer player, CompoundTag data) {
        var persisted = compound(player.getPersistentData(), Player.PERSISTED_NBT_TAG); persisted.put("saodg", data); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
    /** Save projection used by existing XP intents and receipts. Keep their fingerprint format stable. */
    private CompoundTag projection(CompoundTag forgeData) {
        if (!forgeData.contains("SaoProgress", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.native_xp.profile_pending"); }
        var data = forgeData.getCompound("SaoProgress"); CompoundTag result = new CompoundTag();
        if (data.contains("xp") && !data.contains("xp", Tag.TAG_INT)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        int xp = data.getInt("xp");
        if (xp < 0 || xp > SaoCoreApiBridge.maxXp()) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        result.putInt("xp", xp);
        for (String key : new String[] {"saoXpCurveVersion", "saoXpBeforeCurveV2"}) {
            if (data.contains(key)) {
                if (!data.contains(key, Tag.TAG_INT)) { throw new IllegalStateException("saodg.native_xp.conflict"); } result.putInt(key, data.getInt(key));
            }
        }
        return result;
    }
    private CompoundTag liveProjection(ServerPlayer player) {
        projection(player.getPersistentData()); // Check the persisted schema before a Core read can normalize old data.
        int xp = SaoCoreApiBridge.xp(player);
        var result = projection(player.getPersistentData());
        if (xp != result.getInt("xp")) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        return result;
    }
    private static String hash(CompoundTag tag) { return RewardPayload.sha256(RewardCodec.canonical(tag)); }
    private static String curve(CompoundTag projection) { var copy = projection.copy(); copy.remove("xp"); return hash(copy); }
    private static void requireRecipient(ServerPlayer player, NativeExperienceRecord entry) {
        if (!player.getUUID().equals(entry.player)) { throw new IllegalStateException("saodg.reward.not_owner"); }
    }
    private void requireOwner(ServerPlayer player, NativeExperienceRecord entry) {
        requireRecipient(player, entry);
        if (!available() || !OWNER.equals(entry.owner)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
    }
    private CompoundTag receipts(ServerPlayer player) { return compound(own(player), "native_xp_receipts"); }
    public CompoundTag receiptTag(ServerPlayer player, NativeExperienceRecord entry) { requireRecipient(player, entry); return receipts(player).getCompound(entry.id.toString()).copy(); }
    private boolean matches(CompoundTag receipt, NativeExperienceRecord entry) {
        return receipt.contains("schema", Tag.TAG_INT) && receipt.getInt("schema") == 1 && receipt.hasUUID("id") && receipt.getUUID("id").equals(entry.id)
                && receipt.hasUUID("commit") && receipt.getUUID("commit").equals(entry.commit) && receipt.getString("fingerprint").equals(entry.fingerprint)
                && receipt.getString("owner").equals(entry.owner) && receipt.getString("before").equals(hash(entry.before))
                && receipt.contains("expected_xp", Tag.TAG_INT) && receipt.getInt("expected_xp") == entry.expectedXp && receipt.contains("actual_xp", Tag.TAG_INT)
                && receipt.getInt("actual_xp") >= entry.expectedXp
                && receipt.getString("curve").equals(curve(entry.before)) && NativeExperienceRecord.hash(receipt.getString("inventory"));
    }
    public Receipt receipt(ServerPlayer player, NativeExperienceRecord entry) {
        requireRecipient(player, entry);
        var receipts = receipts(player); if (!receipts.contains(entry.id.toString())) { return Receipt.NONE; }
        return receipts.contains(entry.id.toString(), Tag.TAG_COMPOUND) && matches(receipts.getCompound(entry.id.toString()), entry) ? Receipt.MATCH : Receipt.CONFLICT;
    }
    public Plan prepare(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
        requireOwner(player, entry);
        if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { throw new IllegalStateException("saodg.reward.close_container"); }
        if (receipts(player).getAllKeys().size() >= 4096) { throw new IllegalStateException("saodg.reward.receipt_capacity"); }
        if (!active(player)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
        var before = liveProjection(player);
        return new Plan(before, NativeItemReturnPort.inventoryHash(player),
                (int) Math.min(SaoCoreApiBridge.maxXp(), (long) before.getInt("xp") + entry.amount));
    }
    public boolean saveBaseline(ServerPlayer player, NativeExperienceRecord entry, Plan plan) throws Exception {
        requireOwner(player, entry);
        if (!active(player)) { return false; }
        var previous = saves.read(player.getUUID());
        if (previous != null && (!previous.hasUUID("UUID") || !previous.getUUID("UUID").equals(player.getUUID()))) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        if (previous != null && compound(compound(compound(previous.getCompound("ForgeData"), Player.PERSISTED_NBT_TAG), "saodg"), "native_xp_receipts").contains(entry.id.toString())) {
            throw new IllegalStateException("saodg.native_xp.conflict");
        }
        saves.save(player); var disk = saves.read(player.getUUID());
        return active(player) && disk != null && disk.hasUUID("UUID") && disk.getUUID("UUID").equals(player.getUUID())
                && projection(disk.getCompound("ForgeData")).equals(plan.before()) && liveProjection(player).equals(plan.before())
                && plan.inventory().equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))
                && plan.inventory().equals(NativeItemReturnPort.inventoryHash(player));
    }
    public void apply(ServerPlayer player, NativeExperienceRecord entry) {
        requireOwner(player, entry);
        if (!active(player)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { throw new IllegalStateException("saodg.reward.close_container"); }
        if (receipt(player, entry) != Receipt.NONE || !liveProjection(player).equals(entry.before)
                || !entry.inventoryBefore.equals(NativeItemReturnPort.inventoryHash(player))) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        if (!SaoCoreApiBridge.grantXp(player, entry.amount)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
        if (!active(player)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        var after = liveProjection(player);
        if (!curve(after).equals(curve(entry.before)) || after.getInt("xp") < entry.expectedXp) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        CompoundTag receipt = new CompoundTag(); receipt.putInt("schema", 1); receipt.putUUID("id", entry.id); receipt.putUUID("commit", entry.commit);
        receipt.putString("fingerprint", entry.fingerprint); receipt.putString("owner", entry.owner); receipt.putString("before", hash(entry.before));
        receipt.putInt("expected_xp", entry.expectedXp); receipt.putInt("actual_xp", after.getInt("xp")); receipt.putString("curve", curve(after));
        receipt.putString("inventory", NativeItemReturnPort.inventoryHash(player));
        var own = own(player).copy(); var receipts = compound(own, "native_xp_receipts").copy(); receipts.put(entry.id.toString(), receipt); own.put("native_xp_receipts", receipts); putOwn(player, own);
    }
    private boolean containsApplied(CompoundTag forgeData, CompoundTag receipt) {
        return containsAppliedProjection(projection(forgeData), receipt);
    }
    private boolean containsAppliedProjection(CompoundTag current, CompoundTag receipt) {
        return curve(current).equals(receipt.getString("curve")) && current.getInt("xp") >= receipt.getInt("actual_xp");
    }
    public Confirmation saveAndConfirm(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
        requireOwner(player, entry); var memory = receiptTag(player, entry);
        if (!active(player)) { return Confirmation.UNCONFIRMED; }
        if (!matches(memory, entry) || !containsAppliedProjection(liveProjection(player), memory)
                || !memory.getString("inventory").equals(NativeItemReturnPort.inventoryHash(player))) { return Confirmation.CONFLICT; }
        var previous = saves.read(player.getUUID());
        if (previous != null && (!previous.hasUUID("UUID") || !previous.getUUID("UUID").equals(player.getUUID()))) { return Confirmation.CONFLICT; }
        saves.save(player); var disk = saves.read(player.getUUID());
        if (!active(player) || disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { return Confirmation.UNCONFIRMED; }
        var forge = disk.getCompound("ForgeData"); var saved = compound(compound(compound(forge, Player.PERSISTED_NBT_TAG), "saodg"), "native_xp_receipts").getCompound(entry.id.toString());
        if (!saved.equals(memory) || !containsApplied(forge, saved)) { return Confirmation.UNCONFIRMED; }
        return memory.getString("inventory").equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))
                && memory.getString("inventory").equals(NativeItemReturnPort.inventoryHash(player)) ? Confirmation.CONFIRMED : Confirmation.CONFLICT;
    }
    public boolean freshBefore(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
        requireOwner(player, entry); var disk = saves.read(player.getUUID());
        if (!active(player)) { return false; }
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())) { return false; }
        var forge = disk.getCompound("ForgeData"); var saved = compound(compound(compound(forge, Player.PERSISTED_NBT_TAG), "saodg"), "native_xp_receipts");
        return !saved.contains(entry.id.toString()) && projection(forge).equals(entry.before) && liveProjection(player).equals(entry.before)
                && entry.inventoryBefore.equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))
                && entry.inventoryBefore.equals(NativeItemReturnPort.inventoryHash(player));
    }
    public void prune(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
        if (receipt(player, entry) != Receipt.MATCH) { return; }
        var own = own(player).copy(); var receipts = compound(own, "native_xp_receipts").copy(); receipts.remove(entry.id.toString());
        if (receipts.isEmpty()) { own.remove("native_xp_receipts"); } else { own.put("native_xp_receipts", receipts); }
        putOwn(player, own); saves.save(player);
    }
}
