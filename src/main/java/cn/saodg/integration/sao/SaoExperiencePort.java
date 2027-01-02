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
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.forgespi.locating.IModFile;

import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.jar.Manifest;

/** Native PlayerData.xp remains the only mutator. This adapter verifies its bounded result and the real player file. */
public final class SaoExperiencePort implements NativeExperiencePort {
    private static final String PLAYER_DATA = "cn.blockforge.generated.mod1cab0b39.PlayerData";
    private static final String GROWTH = "local.sao.gameplay.GrowthPolicy";
    private static final String AWARD = "local.sao.gameplay.mixin.LevelCurveMixin";
    private static final String MIGRATION = "local.sao.gameplay.mixin.ProgressionDataMixin";
    private static final String RULES = "local.sao.gameplay.ProgressionRules";
    private static final String MIXIN_CONFIG = "sao_gameplay_fixes.mixins.json";
    private final PlayerSaveBarrier saves;
    private final String owner;
    private final int cap;
    private final boolean curveV2;
    public SaoExperiencePort(PlayerSaveBarrier saves) {
        this.saves = saves; String found = ""; int maximum = 0; boolean patched = false;
        try {
            if (SaoExperienceCompatibility.supportsBase(classHash(PLAYER_DATA), classHash("cn.blockforge.generated.mod1cab0b39.ExternalKillXp"))) {
                var mods = ModList.get();
                var combat = mods.getModFileById("sao_combat");
                var fixes = mods.getModFileById("sao_gameplay_fixes");
                var curve = new SaoExperienceCompatibility.CurveClasses(classHash(GROWTH), classHash(AWARD), classHash(MIGRATION));
                if (combat == null && fixes == null && curve.absent()) {
                    maximum = 245025; found = "saodg:sao_xp_r234_v1";
                } else if (combat == null ? SaoExperienceCompatibility.supportsStandaloneCurve(curve) : combatCurve(combat, fixes, curve)) {
                    maximum = ((Number) SaoAreaHooks.invokeNative(GROWTH, "cap", new Class<?>[0])).intValue();
                    if (maximum > 0) { patched = true; found = "saodg:sao_xp_curve_v2_" + maximum; }
                }
            }
        } catch (Exception error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG native XP owner probe unavailable", error);
            found = ""; maximum = 0;
        }
        owner = found; cap = maximum; curveV2 = patched;
    }
    private static boolean combatCurve(IModFileInfo combat, IModFileInfo fixes,
                                       SaoExperienceCompatibility.CurveClasses loaded) throws Exception {
        if (fixes == null || combat.getFile() != fixes.getFile()) { return false; }
        var file = combat.getFile();
        var packaged = new SaoExperienceCompatibility.CurveClasses(
                fileHash(file, classEntry(GROWTH)), fileHash(file, classEntry(AWARD)), fileHash(file, classEntry(MIGRATION)));
        String rules = classHash(RULES);
        if (!packaged.equals(loaded) || !rules.equals(fileHash(file, classEntry(RULES)))) { return false; }
        try (var input = Files.newInputStream(file.findResource("META-INF", "MANIFEST.MF"))) {
            String configs = new Manifest(input).getMainAttributes().getValue("MixinConfigs");
            boolean registered = configs != null && Arrays.stream(configs.split(",")).map(String::trim).anyMatch(MIXIN_CONFIG::equals);
            return SaoExperienceCompatibility.supportsCombatCurve(loaded, rules, fileHash(file, MIXIN_CONFIG), registered);
        }
    }

    private static String classEntry(String name) { return name.replace('.', '/') + ".class"; }

    private static String classHash(String name) throws Exception {
        try (var input = SaoExperiencePort.class.getClassLoader().getResourceAsStream(classEntry(name))) {
            return input == null ? "" : hash(input);
        }
    }

    private static String fileHash(IModFile file, String entry) throws Exception {
        try (var input = Files.newInputStream(file.findResource(entry))) {
            return hash(input);
        }
    }

    private static String hash(InputStream input) throws Exception {
        var bytes = input.readNBytes(2 * 1024 * 1024 + 1);
        if (bytes.length > 2 * 1024 * 1024) { throw new IllegalStateException("oversized XP owner resource"); }
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    public boolean available() { return !owner.isEmpty(); }
    public String id() { return owner; }
    private static boolean active(ServerPlayer player) { return player.server.isSameThread() && player.server.getPlayerList().getPlayer(player.getUUID()) == player && !player.hasDisconnected(); }
    private void initialize(ServerPlayer player) {
        if (!available() || !active(player)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
        var root = player.getPersistentData();
        if (!root.contains("SaoProgress", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.native_xp.profile_pending"); }
        var profile = root.getCompound("SaoProgress");
        if (profile.contains("xp") && !profile.contains("xp", Tag.TAG_INT) || profile.getInt("xp") < 0) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        if (profile.contains("saoXpCurveVersion") && (!profile.contains("saoXpCurveVersion", Tag.TAG_INT)
                || !curveV2 || profile.getInt("saoXpCurveVersion") < 0 || profile.getInt("saoXpCurveVersion") > 2)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
        if (curveV2 && profile.getInt("saoXpCurveVersion") < 2 && profile.getInt("xp") > 245025) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        SaoAreaHooks.invokeNative(PLAYER_DATA, "get", new Class<?>[] {Player.class}, player);
        projection(root);
    }
    public String readiness(ServerPlayer player) {
        if (cn.saodg.platform.forge.AssetGuard.frozen(player)) { return "saodg.native_xp.unconfirmed"; }
        try { initialize(player); return ""; }
        catch (RuntimeException error) {
            String message = error.getMessage();
            if (message != null && message.startsWith("saodg.")) { return message; }
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG native XP readiness check failed for player {}", player.getUUID(), error);
            return "saodg.native_xp.owner_unavailable";
        }
    }
    private static CompoundTag compound(CompoundTag tag, String key) {
        if (tag.contains(key) && !tag.contains(key, Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        return tag.getCompound(key);
    }
    private static CompoundTag own(ServerPlayer player) { return compound(compound(player.getPersistentData(), Player.PERSISTED_NBT_TAG), "saodg"); }
    private static void putOwn(ServerPlayer player, CompoundTag data) {
        var persisted = compound(player.getPersistentData(), Player.PERSISTED_NBT_TAG); persisted.put("saodg", data); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
    private CompoundTag projection(CompoundTag forgeData) {
        if (!forgeData.contains("SaoProgress", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.native_xp.profile_pending"); }
        var data = forgeData.getCompound("SaoProgress"); CompoundTag result = new CompoundTag();
        if (data.contains("xp") && !data.contains("xp", Tag.TAG_INT)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        int xp = data.getInt("xp"); if (xp < 0 || xp > cap) { throw new IllegalStateException("saodg.native_xp.conflict"); } result.putInt("xp", xp);
        for (String key : new String[] {"saoXpCurveVersion", "saoXpBeforeCurveV2"}) {
            if (data.contains(key)) {
                if (!data.contains(key, Tag.TAG_INT)) { throw new IllegalStateException("saodg.native_xp.conflict"); } result.putInt(key, data.getInt(key));
            }
        }
        if (curveV2 && result.getInt("saoXpCurveVersion") != 2) { throw new IllegalStateException("saodg.native_xp.profile_pending"); }
        return result;
    }
    private static String hash(CompoundTag tag) { return RewardPayload.sha256(RewardCodec.canonical(tag)); }
    private static String curve(CompoundTag projection) { var copy = projection.copy(); copy.remove("xp"); return hash(copy); }
    private static void requireRecipient(ServerPlayer player, NativeExperienceRecord entry) {
        if (!player.getUUID().equals(entry.player)) { throw new IllegalStateException("saodg.reward.not_owner"); }
    }
    private void requireOwner(ServerPlayer player, NativeExperienceRecord entry) {
        requireRecipient(player, entry);
        if (!available() || !owner.equals(entry.owner)) { throw new IllegalStateException("saodg.native_xp.owner_unavailable"); }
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
        // Let the actual owner perform any pinned growth migration before establishing the baseline.
        initialize(player);
        var before = projection(player.getPersistentData());
        return new Plan(before, NativeItemReturnPort.inventoryHash(player), (int) Math.min(cap, (long) before.getInt("xp") + entry.amount));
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
                && projection(disk.getCompound("ForgeData")).equals(plan.before()) && projection(player.getPersistentData()).equals(plan.before())
                && plan.inventory().equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))
                && plan.inventory().equals(NativeItemReturnPort.inventoryHash(player));
    }
    public void apply(ServerPlayer player, NativeExperienceRecord entry) {
        requireOwner(player, entry);
        if (!active(player)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        if (player.isUsingItem()) { throw new IllegalStateException("saodg.reward.finish_item_use"); }
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) { throw new IllegalStateException("saodg.reward.close_container"); }
        if (receipt(player, entry) != Receipt.NONE || !projection(player.getPersistentData()).equals(entry.before)
                || !entry.inventoryBefore.equals(NativeItemReturnPort.inventoryHash(player))) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        SaoAreaHooks.invokeNative(PLAYER_DATA, "xp", new Class<?>[] {ServerPlayer.class, int.class}, player, entry.amount);
        if (!active(player)) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        var after = projection(player.getPersistentData());
        if (!curve(after).equals(curve(entry.before)) || after.getInt("xp") < entry.expectedXp) { throw new IllegalStateException("saodg.native_xp.conflict"); }
        CompoundTag receipt = new CompoundTag(); receipt.putInt("schema", 1); receipt.putUUID("id", entry.id); receipt.putUUID("commit", entry.commit);
        receipt.putString("fingerprint", entry.fingerprint); receipt.putString("owner", entry.owner); receipt.putString("before", hash(entry.before));
        receipt.putInt("expected_xp", entry.expectedXp); receipt.putInt("actual_xp", after.getInt("xp")); receipt.putString("curve", curve(after));
        receipt.putString("inventory", NativeItemReturnPort.inventoryHash(player));
        var own = own(player).copy(); var receipts = compound(own, "native_xp_receipts").copy(); receipts.put(entry.id.toString(), receipt); own.put("native_xp_receipts", receipts); putOwn(player, own);
    }
    private boolean containsApplied(CompoundTag forgeData, CompoundTag receipt) {
        var current = projection(forgeData); return curve(current).equals(receipt.getString("curve")) && current.getInt("xp") >= receipt.getInt("actual_xp");
    }
    public Confirmation saveAndConfirm(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
        requireOwner(player, entry); var memory = receiptTag(player, entry);
        if (!active(player)) { return Confirmation.UNCONFIRMED; }
        if (!matches(memory, entry) || !containsApplied(player.getPersistentData(), memory)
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
        return !saved.contains(entry.id.toString()) && projection(forge).equals(entry.before) && projection(player.getPersistentData()).equals(entry.before)
                && entry.inventoryBefore.equals(NativeItemReturnPort.inventoryHash(disk.getList("Inventory", Tag.TAG_COMPOUND)))
                && entry.inventoryBefore.equals(NativeItemReturnPort.inventoryHash(player));
    }
    public void prune(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
        if (receipt(player, entry) != Receipt.MATCH) { return; }
        var own = own(player).copy(); var receipts = compound(own, "native_xp_receipts").copy(); receipts.remove(entry.id.toString());
        if (receipts.isEmpty()) { own.remove("native_xp_receipts"); } else { own.put("native_xp_receipts", receipts); }
        putOwn(player, own); saves.save(player);
    }
    public void committed(ServerPlayer player) {
        if (active(player) && available()) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.SaoNetwork", "sync", new Class<?>[] {ServerPlayer.class}, player); }
    }
}
