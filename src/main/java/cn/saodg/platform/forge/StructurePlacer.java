package cn.saodg.platform.forge;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.layout.Port;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.infrastructure.content.DungeonContent.Part.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Main-thread bounded placement; immutable graph generation never touches a world. */
public final class StructurePlacer implements AutoCloseable {
    public static final class ForeignContentException extends IllegalStateException {
        public ForeignContentException(String message) { super(message); }
    }
    private static final TicketType<UUID> TICKET = TicketType.create("saodg_instance", UUID::compareTo);
    public record Write(BlockPos position, BlockState state) {}
    private final ServerLevel level;
    private final UUID runId;
    private List<Write> writes;
    private List<BlockPos> inspectionPositions;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet readyChunks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private List<ChunkPos> requiredChunks;
    private int[] inspectionSectionEnds;
    private int entranceChunks;
    private static final int MAX_IN_FLIGHT = 8;
    private final Map<Long, java.util.concurrent.CompletableFuture<com.mojang.datafixers.util.Either<net.minecraft.world.level.chunk.ChunkAccess, net.minecraft.server.level.ChunkHolder.ChunkLoadingFailure>>> pending = new HashMap<>();
    private final Map<Long, net.minecraft.world.level.chunk.LevelChunk> loaded = new HashMap<>();
    private final java.util.function.LongSupplier clock;
    private long chunkNanos, checkingNanos, placingNanos, inspected, skippedAir, changedBlocks, chunkWaits, entityWaits, yields, workTicks, maxSliceNanos;
    private final Map<Long, Set<BlockPos>> tickBlockEntities = new HashMap<>();
    private int peakInFlight;
    private long stalledTicks;
    public long stalledTicks() { return stalledTicks; }
    public record Stats(long chunkNanos, long checkingNanos, long placingNanos, long inspected, long skippedAir,
                        long changedBlocks, long chunkWaits, long entityWaits, long yields, long workTicks, long maxSliceNanos, int peakInFlight) {}
    public Stats stats() { return new Stats(chunkNanos, checkingNanos, placingNanos, inspected, skippedAir, changedBlocks,
            chunkWaits, entityWaits, yields, workTicks, maxSliceNanos, peakInFlight); }
    private static long chunkKey(BlockPos pos) { return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4); }
    private static long sectionKey(BlockPos pos) { return net.minecraft.core.SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4); }
    private static List<BlockPos> groupedInspections(List<BlockPos> source) {
        var groups = new LinkedHashMap<Long, List<BlockPos>>();
        source.forEach(pos -> groups.computeIfAbsent(sectionKey(pos), ignored -> new ArrayList<>()).add(pos));
        var result = new ArrayList<BlockPos>(source.size()); groups.values().forEach(result::addAll); return result;
    }
    private static List<Write> groupedWrites(List<Write> source) {
        // Solid blocks first, fluids last; preserve authored order within each chunk section.
        var solid = new LinkedHashMap<Long, List<Write>>(); var fluids = new LinkedHashMap<Long, List<Write>>();
        source.forEach(write -> (write.state().getFluidState().isEmpty() ? solid : fluids)
                .computeIfAbsent(sectionKey(write.position()), ignored -> new ArrayList<>()).add(write));
        var result = new ArrayList<Write>(source.size()); solid.values().forEach(result::addAll); fluids.values().forEach(result::addAll); return result;
    }
    private void indexInspections() {
        // Partitioning the entrance reorders the same positions. Reuse the index storage.
        if (inspectionSectionEnds == null) { inspectionSectionEnds = new int[inspectionPositions.size()]; }
        var order = new LinkedHashSet<Long>();
        entranceChunks = 0;
        for (int start = 0; start < inspectionPositions.size();) {
            var pos = inspectionPositions.get(start);
            if (order.add(chunkKey(pos)) && start < entranceInspections) { entranceChunks++; }
            int end = start + 1; long section = sectionKey(pos);
            while (end < inspectionPositions.size() && sectionKey(inspectionPositions.get(end)) == section) { end++; }
            Arrays.fill(inspectionSectionEnds, start, end, end); start = end;
        }
        requiredChunks = order.stream().map(ChunkPos::new).toList();
    }
    private final Set<ChunkPos> tickets = new HashSet<>();
    private final Set<ChunkPos> entityChecks = new HashSet<>();
    private int cursor;
    private int checked;
    private boolean preflight = true;
    private int primedChunks;
    private int entranceInspections, entranceWrites;
    private boolean entranceReady;
    private final Map<BlockPos, BlockState> entranceGates = new LinkedHashMap<>();

    public void prioritizeEntrance(int slot, Layout layout, DungeonContent.Snapshot snapshot) {
        if (checked != 0 || cursor != 0) { throw new IllegalStateException("placement already started"); }
        var room = layout.rooms().get(0); var def = snapshot.rooms().get(room.definitionId());
        var base = origin(slot, room);
        var footprint = room.shape();
        int stride = footprint.stride();
        boolean[][] occupied = new boolean[footprint.width()][footprint.depth()];
        for (var cell : footprint.cells()) { occupied[cell.x()][cell.z()] = true; }
        java.util.function.Predicate<BlockPos> inside = pos -> {
            int x = pos.getX() - base.getX(), z = pos.getZ() - base.getZ();
            return pos.getY() >= def.baseY() && pos.getY() < def.baseY() + def.height()
                    && x >= 0 && x < footprint.width() * stride && z >= 0 && z < footprint.depth() * stride
                    && occupied[x / stride][z / stride];
        };
        // Both lists are already section-grouped, with solids before fluids. A stable partition
        // preserves that ordering within each phase, including sections straddling the entrance.
        var firstScans = new ArrayList<BlockPos>(); var restScans = new ArrayList<BlockPos>();
        for (var pos : inspectionPositions) { (inside.test(pos) ? firstScans : restScans).add(pos); }
        entranceInspections = firstScans.size(); firstScans.addAll(restScans); inspectionPositions = firstScans;
        var first = new ArrayList<Write>(); var rest = new ArrayList<Write>();
        for (var write : writes) { (inside.test(write.position()) ? first : rest).add(write); }
        entranceWrites = first.size(); first.addAll(rest); writes = first;
        indexInspections();
        var inspected = new HashSet<>(inspectionPositions.subList(0, entranceInspections));
        for (var port : room.ports()) {
            var physical = RoomGeometry.port(port);
            for (var pos : BlockPos.betweenClosed(base.offset(physical.min().x(), physical.min().y(), physical.min().z()),
                    base.offset(physical.max().x(), physical.max().y(), physical.max().z()))) {
                if (inspected.contains(pos)) {
                    var at = pos.immutable();
                    entranceGates.put(at, Blocks.AIR.defaultBlockState());
                }
            }
        }
        for (var write : writes.subList(0, entranceWrites)) { if (entranceGates.containsKey(write.position())) { entranceGates.put(write.position(), write.state()); } }
    }
    public boolean entranceReady() { return entranceReady; }
    public void openEntrance() {
        for (var entry : entranceGates.entrySet()) {
            if (!level.getBlockState(entry.getKey()).is(Blocks.BARRIER)) { throw new ForeignContentException("entrance seal changed"); }
            level.setBlock(entry.getKey(), entry.getValue(), 2 | 16);
        }
        entranceGates.clear();
    }

    public StructurePlacer(ServerLevel level, UUID runId, List<Write> writes) { this(level, runId, writes, System::nanoTime); }
    /** Clock injection permits deterministic verification of cooperative deadlines. */
    public StructurePlacer(ServerLevel level, UUID runId, List<Write> writes, java.util.function.LongSupplier clock) {
        this(level, runId, writes, clock, false);
    }
    static StructurePlacer cached(ServerLevel level, UUID id, List<Write> writes, boolean groupedUnique) {
        return new StructurePlacer(level, id, writes, System::nanoTime, groupedUnique);
    }
    private StructurePlacer(ServerLevel level, UUID runId, List<Write> writes, java.util.function.LongSupplier clock, boolean groupedUnique) {
        this.level = level; this.runId = runId; this.clock = Objects.requireNonNull(clock);
        // Preserve last-write-wins gates/seals, but never place intermediate states or virgin air.
        var finalWrites = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Write>();
        if (!groupedUnique) { for (Write write : writes) { finalWrites.put(write.position().asLong(), write); } }
        Collection<Write> unique = groupedUnique ? writes : finalWrites.values();
        var inspections = new ArrayList<BlockPos>(unique.size()); var placement = new ArrayList<Write>(); var fluids = new ArrayList<Write>();
        var chunkInspections = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<List<BlockPos>>();
        for (Write write : unique) {
            BlockPos position = write.position().immutable();
            long chunk = ChunkPos.asLong(position.getX() >> 4, position.getZ() >> 4);
            if (groupedUnique) { inspections.add(position); }
            else { chunkInspections.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(position); }
            if (!write.state().isAir()) { (write.state().getFluidState().isEmpty() ? placement : fluids).add(new Write(position, write.state())); }
        }
        // Match inspection order to loading order: each ready chunk can be fully inspected
        // while later chunks load, instead of revisiting every chunk for each template layer.
        chunkInspections.values().forEach(inspections::addAll);
        placement.addAll(fluids);
        this.inspectionPositions = List.copyOf(groupedUnique ? inspections : groupedInspections(inspections));
        this.writes = List.copyOf(groupedUnique ? placement : groupedWrites(placement));
        indexInspections();
    }

    public boolean tick(int budget) { return tick(budget, 4, SaodgConfig.GENERATION_SLICE_MS.get()); }
    public boolean tick(int budget, int chunkBudget) { return tick(budget, chunkBudget, SaodgConfig.GENERATION_SLICE_MS.get()); }
    public boolean tick(int budget, int chunkBudget, double sliceMs) {
        if (!level.getServer().isSameThread()) { throw new IllegalStateException("placement must run on the server thread"); }
        if (budget < 1 || budget > 8192 || chunkBudget < 1 || chunkBudget > 4 || !Double.isFinite(sliceMs) || sliceMs <= 0) {
            throw new IllegalArgumentException("invalid placement budget");
        }
        long started = clock.getAsLong(), allowance = Math.max(1, (long) (sliceMs * 1_000_000));
        long loadingBefore = chunkNanos; boolean wasChecking = preflight;
        long previousProgress = (long) checked + cursor + primedChunks + readyChunks.size();
        workTicks++; tickBlockEntities.clear(); level.resetEmptyTime();
        try {
            long prime = clock.getAsLong();
            int limit = !entranceReady && entranceInspections > 0 ? entranceChunks : requiredChunks.size();
            try {
                for (int i = 0; i < chunkBudget && primedChunks < limit && pending.size() < MAX_IN_FLIGHT; i++) {
                    if (clock.getAsLong() - started >= allowance) { yields++; return false; }
                    ChunkPos chunk = requiredChunks.get(primedChunks++);
                    tickets.add(chunk); level.getChunkSource().addRegionTicket(TICKET, chunk, 2, runId, true);
                    pending.put(chunk.toLong(), level.getChunkSource().getChunkFuture(chunk.x, chunk.z,
                            net.minecraft.world.level.chunk.ChunkStatus.FULL, true));
                    peakInFlight = Math.max(peakInFlight, pending.size());
                }
            } finally { chunkNanos += Math.max(0, clock.getAsLong() - prime); }
            int scans = budget * 8;
            if (preflight) {
                int end = !entranceReady && entranceInspections > 0 ? entranceInspections : inspectionPositions.size();
                while (scans > 0 && checked < end) {
                    if (clock.getAsLong() - started >= allowance) { yields++; return false; }
                    BlockPos pos = inspectionPositions.get(checked);
                    if (!load(pos)) { return false; }
                    var chunk = loaded.get(chunkKey(pos));
                    int section = chunk.getSectionIndex(pos.getY());
                    int groupEnd = Math.min(end, inspectionSectionEnds[checked]);
                    // Never trust an old all-air result after yielding, or after the entrance has been built.
                    // Pending block-entity NBT also counts, even when the actual BlockEntity isn't instantiated.
                    var blockEntities = tickBlockEntities.computeIfAbsent(chunkKey(pos), ignored -> chunk.getBlockEntitiesPos());
                    boolean empty = chunk.getSection(section).hasOnlyAir()
                            && blockEntities.stream().noneMatch(at -> (at.getY() >> 4) == (pos.getY() >> 4));
                    if (empty) {
                        int skip = groupEnd - checked;
                        checked = groupEnd; scans--; skippedAir += skip; // one actual section proof, not thousands of fictitious queries
                    } else {
                        if (!chunk.getBlockState(pos).isAir() || blockEntities.contains(pos) || chunk.getBlockEntity(pos) != null) {
                            throw new ForeignContentException("slot preflight found foreign content at " + pos);
                        }
                        checked++; scans--; inspected++;
                    }
                }
                preflight = checked < end;
                return false;
            }
            int end = !entranceReady && entranceInspections > 0 ? entranceWrites : writes.size();
            int count = 0;
            while (count < budget && scans-- > 0 && cursor < end) {
                if ((scans & 31) == 0 && clock.getAsLong() - started >= allowance) { yields++; return false; }
                Write write = writes.get(cursor);
                if (!load(write.position())) { return false; }
                if (!loaded.get(chunkKey(write.position())).getBlockState(write.position()).equals(write.state())) {
                    if (!level.setBlock(write.position(), write.state(), 2 | 16)) { throw new IllegalStateException("block placement rejected at " + write.position()); }
                    count++; changedBlocks++;
                }
                cursor++;
            }
            if (!entranceReady && entranceInspections > 0 && cursor == entranceWrites) {
                entranceGates.keySet().forEach(pos -> level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), 2 | 16));
                entranceReady = true; preflight = true; return false;
            }
            return cursor == writes.size();
        } finally {
            long elapsed = Math.max(0, clock.getAsLong() - started);
            long work = Math.max(0, elapsed - (chunkNanos - loadingBefore));
            if (wasChecking) { checkingNanos += work; } else { placingNanos += work; }
            maxSliceNanos = Math.max(maxSliceNanos, elapsed);
            long progress = (long) checked + cursor + primedChunks + readyChunks.size();
            stalledTicks = progress > previousProgress ? 0 : stalledTicks + 1;
        }
    }

    private boolean load(BlockPos position) {
        long key = chunkKey(position);
        if (readyChunks.contains(key)) { return true; }
        long started = clock.getAsLong();
        try {
            var future = pending.get(key);
            if (future == null || !future.isDone()) { chunkWaits++; return false; }
            var result = future.getNow(null); // isDone above: never wait on chunk IO on the server thread.
            if (result == null || result.left().isEmpty()) { throw new IllegalStateException("chunk loading failed: " + key); }
            ChunkPos pos = new ChunkPos(key);
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) { chunkWaits++; return false; }
            if (!level.areEntitiesLoaded(key)) { entityWaits++; return false; }
            if (preflight && entityChecks.add(pos)) {
                if (!level.getEntities((net.minecraft.world.entity.Entity) null,
                        new net.minecraft.world.phys.AABB(pos.getMinBlockX(), level.getMinBuildHeight(), pos.getMinBlockZ(),
                                pos.getMaxBlockX() + 1, level.getMaxBuildHeight(), pos.getMaxBlockZ() + 1)).isEmpty()) {
                    throw new ForeignContentException("slot preflight found foreign entities in " + pos);
                }
            }
            loaded.put(key, chunk); pending.remove(key); readyChunks.add(key); return true;
        } finally { chunkNanos += Math.max(0, clock.getAsLong() - started); }
    }

    public String stage() { return primedChunks < requiredChunks.size() ? "loading" : preflight ? "checking" : "placing"; }
    public int progressPercent() {
        if (requiredChunks.isEmpty() || inspectionPositions.isEmpty()) { return 100; }
        if (primedChunks < requiredChunks.size()) { return primedChunks * 20 / requiredChunks.size(); }
        return preflight ? 20 + (int) (20L * checked / inspectionPositions.size()) : 40 + (int) (60L * cursor / Math.max(1, writes.size()));
    }
    public int inspectionCount() { return inspectionPositions.size(); }
    public int estimatedWorkTicks(int budget) {
        return (requiredChunks.size() + 1) / 2 + (inspectionPositions.size() + budget * 8 - 1) / (budget * 8)
                + (writes.size() + budget - 1) / budget + 20;
    }
    public int remaining() { return writes.size() - cursor; }
    public int ticketCount() { return tickets.size(); }

    @Override
    public void close() {
        for (ChunkPos chunk : tickets) { level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, runId, true); }
        tickets.clear();
        entityChecks.clear(); readyChunks.clear(); pending.clear(); loaded.clear(); tickBlockEntities.clear();
    }

    public static BlockPos origin(int slot, Layout.PlacedRoom room) {
        return cellOrigin(slot, room.origin().x(), room.origin().z(), room.shape().stride());
    }

    public static BlockPos cellOrigin(int slot, int cellX, int cellZ) {
        return cellOrigin(slot, cellX, cellZ, RoomGeometry.CELL_STRIDE);
    }
    public static BlockPos cellOrigin(int slot, int cellX, int cellZ, int stride) {
        return new BlockPos(slot * 1024 + cellX * stride, 64, cellZ * stride);
    }

    public static BlockPos world(int slot, Layout.PlacedRoom room, DungeonContent.Room definition, Point local) {
        Point rotated = definition.shape().rotatePoint(local, room.rotation(), room.shape().cellSize());
        Point physical = RoomGeometry.expand(rotated, room.shape().cellSize());
        return origin(slot, room).offset(physical.x(), physical.y() + definition.baseY() - 64, physical.z());
    }

    public static List<Write> prepare(ServerLevel level, int slot, Layout layout, DungeonContent.Snapshot snapshot) {
        List<Write> result = new ArrayList<>();
        Set<String> connected = new HashSet<>();
        for (var link : layout.links()) {
            connected.add(link.a() + ":" + link.portA()); connected.add(link.b() + ":" + link.portB());
        }
        Map<String, List<Write>> wallFills = new HashMap<>();
        for (Layout.PlacedRoom room : layout.rooms()) {
            DungeonContent.Room definition = snapshot.rooms().get(room.definitionId());
            Rotation rotation = Rotation.values()[room.rotation()];
            int size = room.shape().cellSize();
            BlockPos roomOrigin = origin(slot, room);
            Map<String, DoorwayWallFill> wallSamples = new HashMap<>();
            if (!definition.portalOnly()) {
                for (var port : room.ports()) {
                    if (!connected.contains(room.index() + ":" + port.id())
                            && !(port.id().equals("boss_portal") && definition.portalScene() != null)) {
                        wallSamples.put(port.id(), new DoorwayWallFill(RoomGeometry.port(port), roomOrigin));
                    }
                }
            }
            Map<BlockPos, BlockState> corners = new HashMap<>();
            for (DungeonContent.Part part : definition.parts()) {
                var template = part.placement();
                List<BlockState> palette = new ArrayList<>();
                for (var value : template.palette()) {
                    CompoundTag blockTag = (CompoundTag) value;
                    var key = new net.minecraft.resources.ResourceLocation(blockTag.getString("Name"));
                    if (!net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(key)) {
                        throw new IllegalArgumentException("unregistered block: " + key);
                    }
                    palette.add(NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), blockTag).rotate(rotation));
                }
                for (int block : template.blocks()) {
                    Point local = new Point(part.offset().x() + Placement.x(block), part.offset().y() + Placement.y(block), part.offset().z() + Placement.z(block));
                    Point rotated = definition.shape().rotatePoint(local, room.rotation(), size);
                    BlockPos position = roomOrigin.offset(RoomGeometry.expand(rotated.x(), size), rotated.y() + definition.baseY() - 64, RoomGeometry.expand(rotated.z(), size));
                    BlockState state = palette.get(Placement.state(block));
                    result.add(new Write(position, state));
                    for (var samples : wallSamples.values()) { samples.capture(position, state); }
                    int localX = Math.floorMod(rotated.x(), size), localZ = Math.floorMod(rotated.z(), size);
                    if ((localX == 0 || localX == size - 1) && (localZ == 0 || localZ == size - 1)) { corners.put(position, state); }
                    for (Point gap : RoomGeometry.internalSeamOffsets(room.shape(), rotated)) {
                        result.add(new Write(position.offset(gap.x(), 0, gap.z()), state));
                    }
                }
            }
            wallSamples.forEach((id, samples) -> wallFills.put(room.index() + ":" + id, samples.writes()));
            // Every orientation of a three-cell concave vertex needs an inside masonry cap.
            // The cap belongs to the diagonally opposite occupied cell, never the missing cell.
            for (int vx = 1; vx < room.shape().width(); vx++) {
                for (int vz = 1; vz < room.shape().depth(); vz++) {
                    var cells = new cn.saodg.domain.layout.Cell[]{new cn.saodg.domain.layout.Cell(vx - 1, vz - 1), new cn.saodg.domain.layout.Cell(vx, vz - 1),
                            new cn.saodg.domain.layout.Cell(vx - 1, vz), new cn.saodg.domain.layout.Cell(vx, vz)};
                    int missing = -1, occupied = 0;
                    for (int i = 0; i < 4; i++) { if (room.shape().cells().contains(cells[i])) { occupied++; } else { missing = i; } }
                    if (occupied != 3) { continue; }
                    var owner = cells[3 - missing]; var first = cells[missing ^ 1]; var second = cells[missing ^ 2];
                    for (int y = definition.baseY(); y < definition.baseY() + definition.height(); y++) {
                        var base = origin(slot, room);
                        var authored = base.offset(owner.x() * room.shape().stride() + (owner.x() < vx ? size - 1 : 0), y - 64, owner.z() * room.shape().stride() + (owner.z() < vz ? size - 1 : 0));
                        var firstAt = base.offset(first.x() * room.shape().stride() + (first.x() < vx ? size - 1 : 0), y - 64, first.z() * room.shape().stride() + (first.z() < vz ? size - 1 : 0));
                        var secondAt = base.offset(second.x() * room.shape().stride() + (second.x() < vx ? size - 1 : 0), y - 64, second.z() * room.shape().stride() + (second.z() < vz ? size - 1 : 0));
                        var current = corners.get(authored); var one = corners.get(firstAt); var two = corners.get(secondAt);
                        if (current != null && current.isAir() && one != null && two != null
                                && net.minecraft.world.level.block.Block.isShapeFullBlock(one.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                                && net.minecraft.world.level.block.Block.isShapeFullBlock(two.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO))) {
                            result.add(new Write(authored.offset(owner.x() < vx ? 1 : 0, 0, owner.z() < vz ? 1 : 0), one));
                        }
                    }
                }
            }
        }
        // Door corridors belong only to graph links between different logical rooms.
        for (var link : layout.links()) {
            if (link.portal()) { continue; }
            var room = layout.rooms().get(link.a());
            bridge(result, origin(slot, room), RoomGeometry.port(Layout.port(room, link.portA())));
        }
        // Visible masonry seals unused ports and the main route's unopened gates.
        var bloodRoute = layout.rooms().stream().anyMatch(room -> room.kind() == Layout.Kind.OUTPOST)
                ? cn.saodg.domain.layout.BloodRoute.of(layout) : null;
        for (var room : layout.rooms()) {
            if (snapshot.rooms().get(room.definitionId()).portalOnly()) { continue; }
            for (var port : room.ports()) {
                if (port.id().equals("boss_portal") && snapshot.rooms().get(room.definitionId()).portalScene() != null) { continue; }
                var fill = wallFills.get(room.index() + ":" + port.id());
                if (fill != null) { result.addAll(fill); continue; }
                boolean portalGate = false;
                for (int i = 0; i < layout.links().size(); i++) {
                    var link = layout.links().get(i);
                    if (((link.a() == room.index() && link.portA().equals(port.id())) || (link.b() == room.index() && link.portB().equals(port.id())))
                            && (link.bossLock() || bloodRoute != null && bloodRoute.keySources().containsKey(i))) {
                        portalGate = link.portal();
                    }
                }
                BlockPos offset = origin(slot, room);
                var physical = RoomGeometry.port(port);
                for (BlockPos pos : BlockPos.betweenClosed(offset.offset(physical.min().x(), physical.min().y(), physical.min().z()),
                        offset.offset(physical.max().x(), physical.max().y(), physical.max().z()))) {
                    boolean arena = room.kind() == Layout.Kind.BOSS && room.origin().equals(Layout.BOSS_ARENA_ORIGIN);
                    result.add(new Write(pos.immutable(), portalGate ? Blocks.STONE_BRICKS.defaultBlockState() : DoorwayBlocks.state(physical, offset, pos, !arena && connected.contains(room.index() + ":" + port.id()), false, false, false)));
                }
            }
        }
        for (int index = 0; index < layout.links().size(); index++) {
            var link = layout.links().get(index); if (link.portal()) { continue; }
            var room = layout.rooms().get(link.a()); var port = RoomGeometry.doorway(Layout.port(room, link.portA()), false);
            var base = origin(slot, room); boolean wither = bloodRoute != null && bloodRoute.keySources().containsKey(index);
            for (var pos : BlockPos.betweenClosed(base.offset(port.min().x(), port.min().y(), port.min().z()), base.offset(port.max().x(), port.max().y(), port.max().z()))) {
                result.add(new Write(pos.immutable(), DoorwayBlocks.state(port, base, pos, true, link.bossLock() || wither, link.bossLock(), wither)));
            }
        }
        return result;
    }

    /** A six-wide walkable connector with its own floor, roof and side walls. */
    private static void bridge(List<Write> writes, BlockPos base, Port port) {
        boolean eastWest = port.facing().dx != 0;
        int axis = eastWest ? port.min().x() + port.facing().dx : port.min().z() + port.facing().dz;
        int start = (eastWest ? port.min().z() : port.min().x()) - 1;
        int end = (eastWest ? port.max().z() : port.max().x()) + 1;
        for (int tangent = start; tangent <= end; tangent++) {
            for (int y = 0; y <= port.max().y() + 1; y++) {
                var position = eastWest ? base.offset(axis, y, tangent) : base.offset(tangent, y, axis);
                var state = y <= 1 || y == port.max().y() + 1 || tangent == start || tangent == end
                        ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState();
                writes.add(new Write(position, state));
            }
        }
    }
}
