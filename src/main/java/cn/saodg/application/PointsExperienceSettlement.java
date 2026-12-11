package cn.saodg.application;

import cn.saodg.api.PointsExperiencePort;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.CleanupJob;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Durable source reservations and permanent paid tombstones for native attribute-XP orbs. */
public final class PointsExperienceSettlement {
    private final MinecraftServer server;
    private final PointsExperiencePort port;
    private final PlayerSaveBarrier saves;
    private final BooleanSupplier worldHealthy;
    private final Path directory;
    private final Map<UUID, CompoundTag> entries = new HashMap<>();
    private final Map<UUID, String> warnings = new HashMap<>();
    private boolean healthy = true;
    private long applicationTick = -1;
    private int applications;

    public PointsExperienceSettlement(MinecraftServer server, PointsExperiencePort port, BooleanSupplier worldHealthy) throws IOException {
        this(server, port, worldHealthy, PlayerSaveBarrier.singlePlayerFiles(server),
                server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/points_settlement"));
    }
    /** Isolated storage/save injection for runtime fixtures; never edits a live player's fixture data. */
    public PointsExperienceSettlement(MinecraftServer server, PointsExperiencePort port, BooleanSupplier worldHealthy,
                                      PlayerSaveBarrier saves, Path directory) throws IOException {
        this.server = server; this.port = port; this.worldHealthy = worldHealthy; this.saves = saves; this.directory = directory;
        if (Files.isSymbolicLink(directory) || Files.isSymbolicLink(directory.getParent())) { throw new IOException("linked points journal preserved"); }
        var manifest = new AtomicNbtStore(directory.resolve("manifest.nbt")); var header = manifest.load();
        if (header == null) {
            if (Files.exists(directory)) { try (var files = Files.list(directory)) { if (files.findAny().isPresent()) { throw new IOException("points manifest missing; assets preserved"); } } }
            header = new CompoundTag(); header.putInt("schema", 1); header.putString("format", "saodg:points_settlement_v1"); manifest.save(header);
        }
        if (header.getInt("schema") != 1 || !header.getString("format").equals("saodg:points_settlement_v1")) { throw new IOException("unsupported points journal"); }
        try (var files = Files.walk(directory, 2)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                if (file.equals(directory.resolve("manifest.nbt"))) { continue; }
                String name = file.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    if (!Files.isRegularFile(file.resolveSibling(name.substring(0, name.length() - 4)))) { throw new IOException("orphan points checkpoint preserved"); }
                    continue;
                }
                if (!name.endsWith(".nbt")) { throw new IOException("unknown points journal file preserved"); }
                if (Files.isSymbolicLink(file) || Files.isSymbolicLink(file.getParent()) || Files.size(file) > 256 * 1024) { throw new IOException("unsupported points journal file"); }
                var entry = new AtomicNbtStore(file).load(); validate(entry);
                if (!file.equals(path(entry.getUUID("id"))) || entries.put(entry.getUUID("id"), entry) != null) { throw new IOException("misplaced points source"); }
                if (entry.getString("state").equals("INTENT") || entry.getString("state").equals("CONFLICT")) {
                    if (AssetGuard.owner(server, entry.getUUID("player")) == null) { AssetGuard.lock(server, entry.getUUID("player"), entry.getUUID("id")); }
                }
            }
        }
    }
    private static void validate(CompoundTag entry) throws IOException {
        if (entry == null || entry.getInt("schema") != 1 || !entry.hasUUID("id") || !entry.hasUUID("run") || !entry.hasUUID("player")
                || !entry.contains("amount", Tag.TAG_INT) || entry.getInt("amount") < 1
                || !java.util.Set.of("READY", "INTENT", "PAID", "CONFLICT").contains(entry.getString("state"))
                || entry.getString("state").equals("INTENT") && !entry.contains("before", Tag.TAG_COMPOUND)) { throw new IOException("invalid points source record"); }
    }
    private Path path(UUID id) { return directory.resolve(id.toString().substring(0, 2)).resolve(id + ".nbt"); }
    private void persist(CompoundTag entry) throws IOException {
        if (!healthy) { throw new IOException("points journal frozen"); }
        validate(entry); Path file = path(entry.getUUID("id"));
        if (Files.isSymbolicLink(file) || Files.isSymbolicLink(file.getParent())) { healthy = false; throw new IOException("linked points source preserved"); }
        try { new AtomicNbtStore(file).save(entry); entries.put(entry.getUUID("id"), entry); }
        catch (IOException error) { healthy = false; throw error; }
    }
    public boolean available() { return healthy && port.available() && worldHealthy.getAsBoolean(); }
    public static boolean hasReceipt(CompoundTag profile, UUID id) {
        if (profile.contains("RewardReceipts") && !profile.contains("RewardReceipts", Tag.TAG_LONG_ARRAY)) { throw new IllegalStateException("saodg.points.conflict"); }
        long[] receipts = profile.getLongArray("RewardReceipts");
        if (receipts.length > 1024 || receipts.length % 2 != 0) { throw new IllegalStateException("saodg.points.conflict"); }
        for (int i = 0; i < receipts.length; i += 2) {
            if (receipts[i] == id.getMostSignificantBits() && receipts[i + 1] == id.getLeastSignificantBits()) { return true; }
        }
        return false;
    }
    private static boolean matches(CompoundTag entry, PointsExperiencePort.Source source) {
        return source != null && entry.getUUID("player").equals(source.player()) && entry.getInt("amount") == source.amount();
    }
    /** Called from vanilla tick and touch dispatch before a reserved source can change. */
    public static boolean holdReservedSource(Entity entity) {
        if (!(entity.level() instanceof net.minecraft.server.level.ServerLevel level) || !level.getServer().isSameThread()) {
            return false;
        }
        var runtime = InstanceService.find(level.getServer());
        var settlement = runtime == null ? null : runtime.pointsExperience();
        return settlement != null && settlement.holdNative(entity);
    }

    /** Once reserved, native ticking/pickup must not race the durable settlement or expire the orb. */
    public boolean holdNative(Entity entity) {
        if (!server.isSameThread()) { return false; }
        var entry = entries.get(entity.getUUID());
        if (entry == null || !(entity.level() instanceof net.minecraft.server.level.ServerLevel level)
                || level.getEntity(entity.getUUID()) != entity || !matches(entry, port.source(entity))) { return false; }
        if (entry.getString("state").equals("PAID")) { entity.discard(); }
        return true;
    }
    public boolean settleEntity(RunRecord run, Entity entity) {
        try { return reserveAndSettle(run, entity); }
        catch (IOException error) { throw new CleanupJob.AssetPendingException("saodg.points.unavailable"); }
    }
    private boolean reserveAndSettle(RunRecord run, Entity entity) throws IOException {
        if (!server.isSameThread()) { throw new IllegalStateException("points settlement requires server thread"); }
        if (run.phase != cn.saodg.domain.run.RunPhase.CLEANING) { return false; }
        var source = port.source(entity); if (source == null) { return false; }
        if (!(entity.level() instanceof net.minecraft.server.level.ServerLevel level) || level.getServer() != server
                || level.getEntity(entity.getUUID()) != entity || !run.members.contains(source.player())) { return false; }
        boolean inside = run.regions.stream().anyMatch(region -> {
            int x = run.slot * 1024 + region.cell().x() * region.stride(), z = region.cell().z() * region.stride();
            return entity.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(x, level.getMinBuildHeight(), z,
                    x + region.stride(), level.getMaxBuildHeight(), z + region.stride()));
        });
        if (!inside) { return false; }
        var entry = entries.get(entity.getUUID());
        if (entry != null && (!matches(entry, source) || !entry.getUUID("run").equals(run.id))) { return false; }
        if (entry == null) {
            if (!available()) { throw new CleanupJob.AssetPendingException("saodg.points.unavailable"); }
            entry = new CompoundTag(); entry.putInt("schema", 1); entry.putUUID("id", entity.getUUID()); entry.putUUID("run", run.id);
            entry.putUUID("player", source.player()); entry.putInt("amount", source.amount()); entry.putString("state", "READY"); persist(entry);
        }
        if (!complete(entry)) { throw new CleanupJob.AssetPendingException("saodg.points.cleanup_wait"); }
        entity.discard(); return true;
    }
    public void tick(RunRecord run) {
        if (!server.isSameThread()) { throw new IllegalStateException("points settlement requires server thread"); }
        if (run.phase != cn.saodg.domain.run.RunPhase.CLEANING || !available()) { return; }
        for (var entry : java.util.List.copyOf(entries.values())) {
            if (entry.getUUID("run").equals(run.id) && !entry.getString("state").equals("PAID")) { complete(entry); }
            if (applicationTick == server.getTickCount() && applications >= 2) { break; }
        }
    }
    public boolean settled(UUID run) {
        return entries.values().stream().noneMatch(entry -> entry.getUUID("run").equals(run) && !entry.getString("state").equals("PAID"));
    }
    private boolean complete(CompoundTag original) {
        UUID id = original.getUUID("id"), owner = original.getUUID("player");
        if (original.getString("state").equals("PAID")) { return true; }
        if (!available() || original.getString("state").equals("CONFLICT")) { return false; }
        ServerPlayer player = server.getPlayerList().getPlayer(owner);
        if (player == null || player.hasDisconnected() || !player.isAlive() || player.isSpectator()) { return false; }
        if (applicationTick != server.getTickCount()) { applicationTick = server.getTickCount(); applications = 0; }
        UUID lock = AssetGuard.owner(server, owner);
        if (applications >= 2 || lock != null && !lock.equals(id) || AssetGuard.writing(player)) { return false; }
        applications++; var entry = original.copy();
        try {
            AssetGuard.lock(server, owner, id);
            CompoundTag profile = port.profile(player);
            boolean receipt = hasReceipt(profile, id);
            if (!receipt) {
                if (!port.eligible(player)) { if (entry.getString("state").equals("READY")) { AssetGuard.unlock(server, owner, id); } return false; }
                if (entry.getString("state").equals("INTENT") && !entry.getCompound("before").equals(profile)) {
                    entry.putString("state", "CONFLICT"); persist(entry); throw new IllegalStateException("saodg.points.conflict");
                }
                // Native PointsOrb also retires rewards when the owner is at the native maximum.
                boolean capped = port.full(player);
                if (!capped) {
                    if (entry.getString("state").equals("READY")) {
                        saveAndVerify(player, profile);
                        entry.put("before", profile.copy()); entry.putString("state", "INTENT"); persist(entry);
                    }
                    if (!port.award(player, entry.getInt("amount"), id)) { return false; }
                    profile = port.profile(player);
                    if (!hasReceipt(profile, id)) { entry.putString("state", "CONFLICT"); persist(entry); throw new IllegalStateException("saodg.points.conflict"); }
                }
                entry.putBoolean("native_cap", capped);
            }
            // A paid tombstone precedes discarding the source and outlives the native 512-entry ring.
            saveAndVerify(player, profile);
            entry.putString("state", "PAID"); persist(entry); AssetGuard.unlock(server, owner, id); warnings.remove(id);
            Saodg.LOGGER.info("SAODG attribute XP settled: source={}, run={}, owner={}, amount={}, nativeCap={}",
                    id, entry.getUUID("run"), owner, entry.getInt("amount"), entry.getBoolean("native_cap"));
            return true;
        } catch (Exception error) {
            String reason = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            if (!reason.equals(warnings.put(id, reason))) { Saodg.LOGGER.warn("SAODG attribute XP waiting: source={}, owner={}, reason={}", id, owner, reason, error); }
            if (entry.getString("state").equals("READY")) { AssetGuard.unlock(server, owner, id); }
            return false;
        }
    }
    private void saveAndVerify(ServerPlayer player, CompoundTag expected) throws Exception {
        saves.save(player); var disk = saves.read(player.getUUID());
        if (disk == null || !disk.hasUUID("UUID") || !disk.getUUID("UUID").equals(player.getUUID())
                || !expected.equals(port.profileFromSave(disk)) || !expected.equals(port.profile(player))) { throw new IOException("attribute XP player save unconfirmed"); }
    }
}
