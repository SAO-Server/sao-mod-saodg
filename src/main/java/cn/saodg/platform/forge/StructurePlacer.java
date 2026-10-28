package cn.saodg.platform.forge;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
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
    private final List<ChunkPos> requiredChunks;
    private final Set<ChunkPos> tickets = new HashSet<>();
    private final Set<ChunkPos> entityChecks = new HashSet<>();
    private int cursor;
    private int checked;
    private boolean preflight = true;
    private int primedChunks;

    public StructurePlacer(ServerLevel level, UUID runId, List<Write> writes) {
        this.level = level; this.runId = runId; this.writes = List.copyOf(writes);
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (Write write : writes) { chunks.add(new ChunkPos(write.position())); }
        this.requiredChunks = List.copyOf(chunks);
    }

    public boolean tick(int budget) {
        if (!level.getServer().isSameThread()) { throw new IllegalStateException("placement must run on the server thread"); }
        // Prime a bounded pipeline instead of waiting serially for each chunk's entity IO.
        // Serial waits across 90 chunks can exhaust the 600-tick generation deadline.
        if (primedChunks < requiredChunks.size()) {
            for (int i = 0; i < 2 && primedChunks < requiredChunks.size(); i++) {
                ChunkPos chunk = requiredChunks.get(primedChunks++);
                tickets.add(chunk);
                level.getChunkSource().addRegionTicket(TICKET, chunk, 2, runId, true);
                level.getChunk(chunk.x, chunk.z);
            }
            return false;
        }
        int scans = budget * 8;
        if (preflight) {
            while (scans-- > 0 && checked < writes.size()) {
                BlockPos pos = writes.get(checked).position();
                if (!load(pos)) { return false; }
                if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) {
                    throw new ForeignContentException("slot preflight found foreign content at " + pos);
                }
                checked++;
            }
            preflight = checked < writes.size();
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
        ChunkPos chunk = new ChunkPos(position);
        if (tickets.add(chunk)) {
            level.getChunkSource().addRegionTicket(TICKET, chunk, 2, runId, true);
            level.getChunk(chunk.x, chunk.z);
        }
        if (!level.areEntitiesLoaded(chunk.toLong())) { return false; }
        if (preflight && entityChecks.add(chunk)) {
            if (!level.getEntities((net.minecraft.world.entity.Entity) null,
                    new net.minecraft.world.phys.AABB(chunk.getMinBlockX(), 0, chunk.getMinBlockZ(),
                            chunk.getMaxBlockX() + 1, 256, chunk.getMaxBlockZ() + 1)).isEmpty()) {
                throw new ForeignContentException("slot preflight found foreign entities in " + chunk);
            }
        }
        return true;
    }

    public int remaining() { return writes.size() - cursor; }
    public int ticketCount() { return tickets.size(); }

    @Override
    public void close() {
        for (ChunkPos chunk : tickets) { level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, runId, true); }
        tickets.clear();
        entityChecks.clear();
    }

    public static BlockPos origin(int slot, Layout.PlacedRoom room) {
        return new BlockPos(slot * 1024 + room.origin().x() * 48, 64, room.origin().z() * 48);
    }

    public static BlockPos world(int slot, Layout.PlacedRoom room, DungeonContent.Room definition, Point local) {
        Point rotated = definition.shape().rotatePoint(local, room.rotation(), 48);
        return origin(slot, room).offset(rotated.x(), rotated.y(), rotated.z());
    }

    public static List<Write> prepare(ServerLevel level, int slot, Layout layout, DungeonContent.Snapshot snapshot) {
        List<Write> result = new ArrayList<>();
        for (Layout.PlacedRoom room : layout.rooms()) {
            DungeonContent.Room definition = snapshot.rooms().get(room.definitionId());
            Rotation rotation = Rotation.values()[room.rotation()];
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
                    Point local = part.offset().add(new Point(pos.getInt(0), pos.getInt(1), pos.getInt(2)));
                    result.add(new Write(world(slot, room, definition, local), palette.get(block.getInt("state"))));
                }
            }
        }
        // Visible masonry seals unused ports and the main route's unopened gates.
        var bloodRoute = layout.rooms().stream().anyMatch(room -> room.kind() == Layout.Kind.OUTPOST)
                ? cn.saodg.domain.layout.BloodRoute.of(layout) : null;
        Set<String> connected = new HashSet<>();
        for (var link : layout.links()) {
            connected.add(link.a() + ":" + link.portA()); connected.add(link.b() + ":" + link.portB());
        }
        for (var room : layout.rooms()) {
            for (var port : room.ports()) {
                boolean locked = false;
                boolean bossDoor = false, witherDoor = false, portalGate = false;
                for (int i = 0; i < layout.links().size(); i++) {
                    var link = layout.links().get(i);
                    if (((link.a() == room.index() && link.portA().equals(port.id())) || (link.b() == room.index() && link.portB().equals(port.id())))
                            && (link.bossLock() || bloodRoute != null && bloodRoute.keySources().containsKey(i))) {
                        locked = true; bossDoor = link.bossLock(); witherDoor = !bossDoor; portalGate = link.portal();
                    }
                }
                BlockPos offset = origin(slot, room);
                for (BlockPos pos : BlockPos.betweenClosed(offset.offset(port.min().x(), port.min().y(), port.min().z()),
                        offset.offset(port.max().x(), port.max().y(), port.max().z()))) {
                    boolean arena = room.kind() == Layout.Kind.BOSS && room.origin().equals(Layout.BOSS_ARENA_ORIGIN);
                    result.add(new Write(pos.immutable(), portalGate ? Blocks.STONE_BRICKS.defaultBlockState() : DoorwayBlocks.state(port, offset, pos, !arena && connected.contains(room.index() + ":" + port.id()), locked, bossDoor, witherDoor)));
                }
            }
        }
        return result;
    }
}
