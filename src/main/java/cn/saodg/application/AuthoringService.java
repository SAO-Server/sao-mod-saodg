package cn.saodg.application;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.*;
import cn.saodg.infrastructure.content.ContentCatalog;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.util.*;

/** Dedicated preview slots 8/9; their manifests never overlap the four gameplay slots. */
public final class AuthoringService {
    @FunctionalInterface public interface Teleporter {
        void move(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch);
    }
    public enum Phase { PLACING, READY, CLEANING, QUARANTINED }
    private static final class Preview {
        UUID id; UUID owner; int slot; int rotation; String room; String hash; Phase phase; BlockPos arrival;
        String error = ""; List<RunRecord.Region> regions; StructurePlacer placer; CleanupJob cleanup; long activeTicks;
    }
    private final MinecraftServer server;
    private final InstanceService instances;
    private final ContentCatalog catalog;
    private final Teleporter teleport;
    private final AtomicNbtStore journal;
    private final Map<UUID, Preview> previews = new LinkedHashMap<>();
    private final Map<UUID, CompoundTag> visitors = new LinkedHashMap<>();
    private boolean healthy = true;

    public AuthoringService(MinecraftServer server, InstanceService instances, ContentCatalog catalog, Teleporter teleport) throws IOException {
        this.server = server; this.instances = instances; this.catalog = catalog; this.teleport = teleport;
        journal = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/authoring.nbt"));
        CompoundTag saved = journal.load();
        if (saved == null && java.nio.file.Files.exists(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/authoring.nbt.tmp"))) {
            throw new IOException("authoring temporary journal exists without authoritative file; preserved");
        }
        if (saved != null) {
            if (saved.getInt("schema") < 1 || saved.getInt("schema") > 3 || !saved.contains("previews", Tag.TAG_LIST) || !saved.contains("visitors", Tag.TAG_LIST)) { throw new IOException("unknown/corrupt authoring schema"); }
            cn.saodg.infrastructure.persistence.RewardCodec.requireList(saved, "previews"); cn.saodg.infrastructure.persistence.RewardCodec.requireList(saved, "visitors");
            if (saved.getList("previews", Tag.TAG_COMPOUND).size() > 2 || saved.getList("visitors", Tag.TAG_COMPOUND).size() > 128) { throw new IOException("authoring capacity exceeded"); }
            Set<Integer> slots = new HashSet<>();
            try {
                for (Tag value : saved.getList("previews", Tag.TAG_COMPOUND)) {
                    var tag = (CompoundTag) value; Preview preview = new Preview(); preview.id = tag.getUUID("id"); preview.owner = tag.getUUID("owner");
                    preview.slot = tag.getInt("slot"); preview.rotation = tag.getInt("rotation"); preview.room = tag.getString("room"); preview.hash = tag.getString("hash");
                    Phase old = Phase.valueOf(tag.getString("phase")); preview.phase = old == Phase.QUARANTINED ? old : Phase.CLEANING;
                    preview.error = tag.getString("error"); preview.arrival = new BlockPos(tag.getInt("arrival_x"), tag.getInt("arrival_y"), tag.getInt("arrival_z"));
                    List<RunRecord.Region> regions = new ArrayList<>();
                    for (Tag region : tag.getList("regions", Tag.TAG_COMPOUND)) {
                        CompoundTag r = (CompoundTag) region; regions.add(new RunRecord.Region(0, new Cell(r.getInt("x"), r.getInt("z")), r.getInt("height"), false, RunRecord.regionStride(r), RunRecord.regionBaseY(r)));
                    }
                    preview.regions = List.copyOf(regions);
                    if (preview.slot < 8 || preview.slot > 9 || !slots.add(preview.slot) || regions.isEmpty() || regions.size() > 36
                            || regions.stream().map(RunRecord.Region::stride).distinct().count() != 1
                            || regions.stream().map(RunRecord.Region::baseY).distinct().count() != 1
                            || regions.stream().map(RunRecord.Region::height).distinct().count() != 1
                            || regions.stream().map(RunRecord.Region::cell).distinct().count() != regions.size() || previews.put(preview.id, preview) != null) {
                        throw new IOException("invalid authoring reservation");
                    }
                }
                for (Tag value : saved.getList("visitors", Tag.TAG_COMPOUND)) {
                    var tag = ((CompoundTag) value).copy(); UUID player = tag.getUUID("id"); ReturnLocation.load(tag.getCompound("location"));
                    if (!tag.hasUUID("preview")) { throw new IOException("invalid authoring visitor identity"); }
                    if (visitors.put(player, tag) != null) { throw new IOException("duplicate authoring visitor"); }
                }
            } catch (RuntimeException error) { throw new IOException("corrupt authoring records preserved", error); }
        }
        checkpoint();
    }

    public UUID preview(UUID actor, String roomId, int degrees) throws Exception {
        check(); if (degrees != 0 && degrees != 90 && degrees != 180 && degrees != 270) { throw new IllegalArgumentException("saodg.authoring.rotation"); }
        if (previews.size() >= 2) { throw new IllegalStateException("saodg.authoring.capacity"); }
        var snapshot = catalog.snapshot(); var definition = snapshot.rooms().get(roomId);
        if (definition == null || !definition.rotations().contains(degrees / 90)) { throw new IllegalArgumentException("saodg.authoring.room_unavailable"); }
        int slot = previews.values().stream().anyMatch(p -> p.slot == 8) ? 9 : 8;
        int turns = degrees / 90; RoomShape shape = definition.shape().rotate(turns);
        Layout.PlacedRoom room = new Layout.PlacedRoom(0, roomId, definition.kind(), new Cell(0, 0), turns, shape,
                definition.ports().stream().map(port -> port.rotate(definition.shape(), turns, 48)).toList());
        UUID id = UUID.randomUUID(); var layout = new Layout(0, snapshot.hash(), List.of(room), List.of());
        Preview preview = new Preview(); preview.id = id; preview.owner = actor; preview.slot = slot; preview.rotation = degrees;
        preview.room = roomId; preview.hash = snapshot.hash(); preview.phase = Phase.PLACING;
        preview.regions = room.occupied().stream().map(cell -> new RunRecord.Region(0, cell, definition.height(), false, cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE, definition.baseY())).toList();
        preview.arrival = StructurePlacer.world(slot, room, definition, definition.arrival());
        preview.placer = new StructurePlacer(level(), id, StructurePlacer.prepare(level(), slot, layout, snapshot));
        previews.put(id, preview); checkpoint();
        Saodg.LOGGER.info("SAODG authoring reservation: actor={}, preview={}, room={}, rotation={}, slot={}", actor, id, roomId, degrees, slot);
        return id;
    }
    public List<CompoundTag> views() { return previews.values().stream().map(this::save).toList(); }
    public boolean visitor(UUID player) { return visitors.containsKey(player); }
    public boolean hasPersonalMarker(ServerPlayer player) { return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").contains("authoring_return", Tag.TAG_COMPOUND); }

    public void visit(ServerPlayer player, UUID id) throws Exception {
        check(); Preview preview = require(id);
        if (!player.hasPermissions(2) || preview.phase != Phase.READY || instances.runForPlayer(player.getUUID()) != null
                || instances.lobbyFor(player.getUUID()) != null || visitors.containsKey(player.getUUID()) || AssetGuard.frozen(player)
                || InstanceServiceDimension.isDungeon(player.level().dimension())) { throw new IllegalStateException("saodg.authoring.visit_unavailable"); }
        if (visitors.size() >= 128) { throw new IllegalStateException("saodg.authoring.capacity"); }
        if (!ReturnLocation.safe(level(), preview.arrival.getX() + .5, preview.arrival.getY(), preview.arrival.getZ() + .5)) { throw new IOException("preview arrival unsafe"); }
        CompoundTag marker = new CompoundTag(); marker.putUUID("id", player.getUUID()); marker.putUUID("preview", id); marker.put("location", ReturnLocation.capture(player).save());
        visitors.put(player.getUUID(), marker); checkpoint();
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG); var dungeon = persisted.getCompound("saodg");
        dungeon.put("authoring_return", marker.getCompound("location").copy()); persisted.put("saodg", dungeon); player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        player.setGameMode(GameType.CREATIVE); teleport.move(player, level(), preview.arrival.getX() + .5, preview.arrival.getY(), preview.arrival.getZ() + .5, 0, 0);
        player.sendSystemMessage(Component.translatable("saodg.authoring.visiting", id.toString()));
    }
    public boolean recoverVisitor(ServerPlayer player) throws Exception {
        if (!server.isSameThread()) { throw new IllegalStateException("authoring return is server-thread only"); }
        CompoundTag marker = visitors.get(player.getUUID());
        if (marker == null && !hasPersonalMarker(player)) { return false; }
        ReturnLocation original = ReturnLocation.load(marker == null
                ? player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").getCompound("authoring_return") : marker.getCompound("location"));
        ReturnLocation destination = original.safeDestination(server);
        if (player.connection == null || player.connection.player != player) { throw new IOException("preview return awaits current connection"); }
        teleport.move(player, server.getLevel(destination.dimension()), destination.x(), destination.y(), destination.z(), destination.yaw(), destination.pitch());
        player.setGameMode(original.gameMode());
        if (!player.level().dimension().equals(destination.dimension()) || player.position().distanceToSqr(destination.x(), destination.y(), destination.z()) > 4) { throw new IOException("preview return rejected"); }
        // Legacy visitors may have only a personal marker. Confirm their destination with the marker still on disk first.
        if (marker == null) { PlayerReturnConfirmation.saveAndConfirm(player, destination); }
        PlayerReturnConfirmation.saveAndConfirm(player, destination, "authoring_return"); visitors.remove(player.getUUID()); checkpoint();
        player.sendSystemMessage(Component.translatable("saodg.run.returned")); return true;
    }
    public void clear(UUID actor, UUID id) throws Exception {
        check(); Preview preview = require(id);
        for (var entry : new ArrayList<>(visitors.entrySet())) {
            if (!entry.getValue().getUUID("preview").equals(id)) { continue; }
            var player = server.getPlayerList().getPlayer(entry.getKey()); if (player != null) { recoverVisitor(player); }
        }
        if (preview.placer != null) { preview.placer.close(); } if (preview.cleanup != null) { preview.cleanup.close(); preview.cleanup = null; }
        preview.phase = Phase.CLEANING; preview.error = ""; checkpoint();
        Saodg.LOGGER.warn("SAODG authoring cleanup requested: actor={}, preview={}", actor, id);
    }
    /** Returns whether this tick consumed the global world-edit job slot. */
    public boolean tick(boolean worldBudgetAvailable) {
        if (!healthy || !worldBudgetAvailable) { return false; }
        for (Preview preview : new ArrayList<>(previews.values())) {
            if (preview.phase == Phase.READY || preview.phase == Phase.QUARANTINED) { continue; }
            try {
                if (preview.phase == Phase.PLACING) {
                    if (++preview.activeTicks > 1200) { throw new IOException("authoring placement timeout"); }
                    if (preview.placer.tick(SaodgConfig.BLOCK_BUDGET.get())) {
                        level().getChunkSource().save(true); preview.placer.close(); preview.phase = Phase.READY; checkpoint();
                    }
                } else {
                    if (preview.cleanup == null) { preview.cleanup = new CleanupJob(level(), preview.id, preview.slot, preview.regions, entity -> false); }
                    if (preview.cleanup.tick(SaodgConfig.cleanupBudget())) {
                        level().getChunkSource().save(true); preview.cleanup.close(); previews.remove(preview.id); checkpoint();
                    }
                }
            } catch (Exception error) {
                preview.phase = Phase.QUARANTINED; preview.error = error.getMessage();
                if (preview.placer != null) { preview.placer.close(); } if (preview.cleanup != null) { preview.cleanup.close(); }
                try { checkpoint(); } catch (Exception checkpointError) {
                    healthy = false;
                    Saodg.LOGGER.warn("SAODG authoring quarantine checkpoint failed for preview {}; freezing journal", preview.id, checkpointError);
                }
                Saodg.LOGGER.error("SAODG authoring preview quarantined: {}", preview.id, error);
            }
            return true;
        }
        return false;
    }
    public void stop() {
        for (var id : new ArrayList<>(visitors.keySet())) {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null) { try { recoverVisitor(player); } catch (Exception error) { Saodg.LOGGER.error("SAODG preview return pending: {}", id, error); } }
        }
        for (Preview preview : previews.values()) { if (preview.placer != null) { preview.placer.close(); } if (preview.cleanup != null) { preview.cleanup.close(); } }
        try { checkpoint(); } catch (Exception error) { Saodg.LOGGER.error("SAODG authoring stop checkpoint pending", error); }
    }
    private Preview require(UUID id) { Preview preview = previews.get(id); if (preview == null) { throw new IllegalArgumentException("saodg.authoring.unknown_preview"); } return preview; }
    private ServerLevel level() { return Objects.requireNonNull(server.getLevel(InstanceServiceDimension.KEY)); }
    private void check() { if (!server.isSameThread() || !healthy) { throw new IllegalStateException("saodg.authoring.not_ready"); } }
    private void checkpoint() throws IOException {
        if (!healthy) { throw new IOException("authoring journal frozen"); }
        CompoundTag state = new CompoundTag(); state.putInt("schema", 3); ListTag saved = new ListTag(); previews.values().forEach(preview -> saved.add(save(preview))); state.put("previews", saved);
        ListTag returns = new ListTag(); visitors.values().forEach(marker -> returns.add(marker.copy())); state.put("visitors", returns);
        try { journal.save(state); } catch (IOException error) {
            healthy = false;
            for (Preview preview : previews.values()) { if (preview.placer != null) { preview.placer.close(); } if (preview.cleanup != null) { preview.cleanup.close(); } }
            throw error;
        }
    }
    private CompoundTag save(Preview preview) {
        CompoundTag tag = new CompoundTag(); tag.putUUID("id", preview.id); tag.putUUID("owner", preview.owner); tag.putInt("slot", preview.slot);
        tag.putInt("rotation", preview.rotation); tag.putString("room", preview.room); tag.putString("hash", preview.hash); tag.putString("phase", preview.phase.name());
        tag.putString("error", preview.error == null ? "" : preview.error); tag.putInt("arrival_x", preview.arrival.getX()); tag.putInt("arrival_y", preview.arrival.getY()); tag.putInt("arrival_z", preview.arrival.getZ());
        ListTag regions = new ListTag();
        for (var region : preview.regions) { CompoundTag r = new CompoundTag(); r.putInt("x", region.cell().x()); r.putInt("z", region.cell().z()); r.putInt("height", region.height()); r.putInt("stride", region.stride()); r.putInt("base_y", region.baseY()); regions.add(r); }
        tag.put("regions", regions); return tag;
    }
}
