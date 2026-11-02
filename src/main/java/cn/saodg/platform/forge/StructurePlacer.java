package cn.saodg.platform.forge;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.layout.Port;
import cn.saodg.infrastructure.content.DungeonContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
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
    private final List<Write> writes;
    private final List<BlockPos> inspectionPositions;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet readyChunks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private final List<ChunkPos> requiredChunks;
    private final Set<ChunkPos> tickets = new HashSet<>();
    private final Set<ChunkPos> entityChecks = new HashSet<>();
    private int cursor;
    private int checked;
    private boolean preflight = true;
    private int primedChunks;

    public StructurePlacer(ServerLevel level, UUID runId, List<Write> writes) {
        this.level = level; this.runId = runId;
        // Preserve last-write-wins gates/seals, but never place intermediate states or virgin air.
        var finalWrites = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Write>();
        for (Write write : writes) { finalWrites.put(write.position().asLong(), write); }
        var inspections = new ArrayList<BlockPos>(finalWrites.size()); var placement = new ArrayList<Write>(); var fluids = new ArrayList<Write>();
        var chunkInspections = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<List<BlockPos>>();
        for (Write write : finalWrites.values()) {
            BlockPos position = write.position().immutable();
            long chunk = ChunkPos.asLong(position.getX() >> 4, position.getZ() >> 4);
            chunkInspections.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(position);
            if (!write.state().isAir()) { (write.state().getFluidState().isEmpty() ? placement : fluids).add(new Write(position, write.state())); }
        }
        // Match inspection order to loading order: each ready chunk can be fully inspected
        // while later chunks load, instead of revisiting every chunk for each template layer.
        chunkInspections.values().forEach(inspections::addAll);
        placement.addAll(fluids);
        this.inspectionPositions = List.copyOf(inspections); this.writes = List.copyOf(placement);
        this.requiredChunks = chunkInspections.keySet().longStream().mapToObj(ChunkPos::new).toList();
    }

    public boolean tick(int budget) {
        if (!level.getServer().isSameThread()) { throw new IllegalStateException("placement must run on the server thread"); }
        // Prime a bounded pipeline instead of waiting serially for each chunk's entity IO.
        // Serial waits across 90 chunks can exhaust the 600-tick generation deadline.
        if (primedChunks < requiredChunks.size()) {
            long primeStarted = System.nanoTime();
            for (int i = 0; i < 4 && primedChunks < requiredChunks.size(); i++) {
                ChunkPos chunk = requiredChunks.get(primedChunks++);
                tickets.add(chunk);
                level.getChunkSource().addRegionTicket(TICKET, chunk, 2, runId, true);
                level.getChunk(chunk.x, chunk.z);
                if (System.nanoTime() - primeStarted >= 2_000_000L) { break; }
            }
            // Inspect already-ready chunks while the remaining bounded loading pipeline advances.
            // Full preflight still finishes before the first placement write.
        }
        int scans = budget * 8;
        if (preflight) {
            while (scans-- > 0 && checked < inspectionPositions.size()) {
                BlockPos pos = inspectionPositions.get(checked);
                if (!load(pos)) { return false; }
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) {
                    throw new ForeignContentException("slot preflight found foreign content at " + pos);
                }
                checked++;
            }
            preflight = checked < inspectionPositions.size();
            return false;
        }
        for (int count = 0; count < budget && scans-- > 0 && cursor < writes.size(); cursor++) {
            Write write = writes.get(cursor);
            if (!load(write.position())) { return false; }
            if (!level.getBlockState(write.position()).equals(write.state())) {
                if (!level.setBlock(write.position(), write.state(), 2 | 16)) {
                    throw new IllegalStateException("block placement rejected at " + write.position());
                }
                count++;
            }
        }
        return cursor == writes.size();
    }

    private boolean load(BlockPos position) {
        long key = ChunkPos.asLong(position.getX() >> 4, position.getZ() >> 4);
        if (readyChunks.contains(key)) { return true; }
        ChunkPos chunk = new ChunkPos(key);
        // Overlapped inspection must never bypass the per-tick chunk-loading budget.
        if (primedChunks < requiredChunks.size() && !tickets.contains(chunk)) { return false; }
        if (tickets.add(chunk)) {
            level.getChunkSource().addRegionTicket(TICKET, chunk, 2, runId, true);
            level.getChunk(chunk.x, chunk.z);
        }
        if (!level.areEntitiesLoaded(key)) { return false; }
        if (preflight && entityChecks.add(chunk)) {
            if (!level.getEntities((net.minecraft.world.entity.Entity) null,
                    new net.minecraft.world.phys.AABB(chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ(),
                            chunk.getMaxBlockX() + 1, level.getMaxBuildHeight(), chunk.getMaxBlockZ() + 1)).isEmpty()) {
                throw new ForeignContentException("slot preflight found foreign entities in " + chunk);
            }
        }
        readyChunks.add(key);
        return true;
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
        entityChecks.clear(); readyChunks.clear();
    }

    public static BlockPos origin(int slot, Layout.PlacedRoom room) {
        return new BlockPos(slot * 1024 + room.origin().x() * RoomGeometry.CELL_STRIDE, 64, room.origin().z() * RoomGeometry.CELL_STRIDE);
    }

    public static BlockPos world(int slot, Layout.PlacedRoom room, DungeonContent.Room definition, Point local) {
        Point rotated = definition.shape().rotatePoint(local, room.rotation(), 48);
        Point physical = RoomGeometry.expand(rotated);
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
                CompoundTag templateTag = part.nbt();
                List<BlockState> palette = new ArrayList<>();
                for (Tag value : templateTag.getList("palette", Tag.TAG_COMPOUND)) {
                    CompoundTag blockTag = (CompoundTag) value;
                    var key = new net.minecraft.resources.ResourceLocation(blockTag.getString("Name"));
                    if (!net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(key)) {
                        throw new IllegalArgumentException("unregistered block: " + key);
                    }
                    palette.add(NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), blockTag).rotate(rotation));
                }
                for (Tag value : templateTag.getList("blocks", Tag.TAG_COMPOUND)) {
                    CompoundTag block = (CompoundTag) value;
                    var pos = block.getList("pos", Tag.TAG_INT);
                    Point local = new Point(part.offset().x() + pos.getInt(0), part.offset().y() + pos.getInt(1), part.offset().z() + pos.getInt(2));
                    Point rotated = definition.shape().rotatePoint(local, room.rotation(), RoomGeometry.TEMPLATE_SIZE);
                    BlockPos position = roomOrigin.offset(RoomGeometry.expand(rotated.x()), rotated.y() + definition.baseY() - 64, RoomGeometry.expand(rotated.z()));
                    BlockState state = palette.get(block.getInt("state"));
                    result.add(new Write(position, state));
                    for (var samples : wallSamples.values()) { samples.capture(position, state); }
                    int localX = Math.floorMod(rotated.x(), 48), localZ = Math.floorMod(rotated.z(), 48);
                    if ((localX == 0 || localX == 47) && (localZ == 0 || localZ == 47)) { corners.put(position, state); }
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
                        var authored = base.offset(owner.x() * 49 + (owner.x() < vx ? 47 : 0), y - 64, owner.z() * 49 + (owner.z() < vz ? 47 : 0));
                        var firstAt = base.offset(first.x() * 49 + (first.x() < vx ? 47 : 0), y - 64, first.z() * 49 + (first.z() < vz ? 47 : 0));
                        var secondAt = base.offset(second.x() * 49 + (second.x() < vx ? 47 : 0), y - 64, second.z() * 49 + (second.z() < vz ? 47 : 0));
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
