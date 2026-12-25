package cn.saodg.platform.forge;

import cn.saodg.infrastructure.persistence.RunRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Inspect the entire manifest before erasing; unknown assets always stop cleanup. */
public final class CleanupJob implements AutoCloseable {
    /** Known assets awaiting native settlement retain tickets and retry; they are not foreign content. */
    public static final class AssetPendingException extends IllegalStateException {
        public AssetPendingException(String reason) { super(reason); }
    }
    private static final TicketType<UUID> TICKET = TicketType.create("saodg_cleanup", UUID::compareTo);
    private static final long SLICE_NANOS = 3_000_000L;
    private final ServerLevel level;
    private final UUID id;
    private final int slot;
    private final java.util.List<RunRecord.Region> regions;
    private final Predicate<Entity> ownedTemporaryEntity;
    private final Predicate<net.minecraft.world.level.block.entity.BlockEntity> ownedTemporaryBlockEntity;
    private final Set<ChunkPos> tickets = new HashSet<>();
    private int regionIndex;
    private int cursor;
    private boolean preflight = true;
    private boolean discardWorld;

    public CleanupJob(ServerLevel level, RunRecord run, Predicate<Entity> ownedTemporaryEntity) {
        this(level, run.id, run.slot, run.regions, ownedTemporaryEntity);
    }
    public CleanupJob(ServerLevel level, RunRecord run, Predicate<Entity> ownedTemporaryEntity,
                      Predicate<net.minecraft.world.level.block.entity.BlockEntity> ownedTemporaryBlockEntity) {
        this(level, run.id, run.slot, run.regions, ownedTemporaryEntity, ownedTemporaryBlockEntity);
        this.discardWorld = run.dimensionNumber > 0;
    }
    public CleanupJob(ServerLevel level, UUID id, int slot, java.util.List<RunRecord.Region> regions, Predicate<Entity> ownedTemporaryEntity) {
        this(level, id, slot, regions, ownedTemporaryEntity, blockEntity -> false);
    }
    public CleanupJob(ServerLevel level, UUID id, int slot, java.util.List<RunRecord.Region> regions, Predicate<Entity> ownedTemporaryEntity,
                      Predicate<net.minecraft.world.level.block.entity.BlockEntity> ownedTemporaryBlockEntity) {
        if (slot < 0 || slot >= cn.saodg.domain.instance.SlotAllocator.CAPACITY || regions.isEmpty() || regions.size() > 40) { throw new IllegalArgumentException("invalid cleanup manifest"); }
        this.level = level; this.id = id; this.slot = slot; this.regions = java.util.List.copyOf(regions); this.ownedTemporaryEntity = ownedTemporaryEntity;
        this.ownedTemporaryBlockEntity = ownedTemporaryBlockEntity;
    }

    public boolean tick(int budget) {
        if (!level.getServer().isSameThread()) { throw new IllegalStateException("cleanup must run on the server thread"); }
        long started = System.nanoTime();
        int inspected = 0;
        int scans = budget * 8;
        int changes = 0;
        while (scans-- > 0 && changes < budget && regionIndex < regions.size()) {
            // Yield only between positions; retain both passes and exact cursors. Chunk loading and
            // individual Forge callbacks may exceed this cooperative slice, so it is not a hard deadline.
            if ((inspected++ & 63) == 0 && inspected > 1 && System.nanoTime() - started >= SLICE_NANOS) { return false; }
            RunRecord.Region region = regions.get(regionIndex);
            int size = region.stride();
            int x = slot * 1024 + region.cell().x() * size, z = region.cell().z() * size;
            if (cursor == 0) {
                for (int cx = x >> 4; cx <= (x + size - 1) >> 4; cx++) {
                    for (int cz = z >> 4; cz <= (z + size - 1) >> 4; cz++) {
                        ChunkPos chunk = new ChunkPos(cx, cz);
                        if (tickets.add(chunk)) {
                            level.getChunkSource().addRegionTicket(TICKET, chunk, 2, id, true);
                            level.getChunk(cx, cz);
                        }
                        if (!level.areEntitiesLoaded(chunk.toLong())) { return false; }
                        if (discardWorld) {
                            var loaded = level.getChunk(cx, cz);
                            for (BlockPos pos : loaded.getBlockEntitiesPos()) {
                                var blockEntity = loaded.getBlockEntity(pos);
                                if (blockEntity != null && !ownedTemporaryBlockEntity.test(blockEntity)) {
                                    throw new StructurePlacer.ForeignContentException("cleanup found unknown block entity: " + pos);
                                }
                            }
                        }
                    }
                }
                if (discardWorld) { regionIndex++; continue; }
                for (Entity entity : level.getEntities((Entity) null, new AABB(x, level.getMinBuildHeight(), z, x + size, level.getMaxBuildHeight(), z + size))) {
                    if (!ownedTemporaryEntity.test(entity)) {
                        throw new StructurePlacer.ForeignContentException("cleanup found unknown entity or player asset: "
                                + String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())) + " " + entity.getUUID());
                    }
                    if (!preflight) { entity.discard(); }
                }
            }
            if (cursor == 0 && !preflight) {
                level.getFluidTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(
                        x, region.baseY(), z, x + size - 1, region.baseY() + region.height() - 1, z + size - 1));
            }
            int index = cursor++;
            BlockPos pos = new BlockPos(x + index % size, region.baseY() + region.height() - 1 - index / (size * size), z + index / size % size);
            var blockEntity = level.getBlockEntity(pos);
            if (blockEntity != null && !ownedTemporaryBlockEntity.test(blockEntity)) { throw new StructurePlacer.ForeignContentException("cleanup found unknown block entity: " + pos); }
            if (!preflight && !level.getBlockState(pos).isAir()) {
                // Ownership was checked again above. Drain only approved temporary
                // contents so vanilla chest removal cannot leave item entities in a freed slot.
                if (blockEntity instanceof net.minecraft.world.Container container) { container.clearContent(); }
                if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16)) { throw new IllegalStateException("cleanup write rejected: " + pos); }
                changes++;
            }
            if (cursor >= size * size * region.height()) {
                if (!preflight) {
                    level.getFluidTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(
                            x, region.baseY(), z, x + size - 1, region.baseY() + region.height() - 1, z + size - 1));
                }
                regionIndex++;
                cursor = 0;
            }
        }
        if (regionIndex == regions.size() && preflight && !discardWorld) { preflight = false; regionIndex = 0; return false; }
        if (discardWorld && regionIndex == regions.size()) {
            for (Entity entity : level.getAllEntities()) {
                if (!entity.isRemoved() && !ownedTemporaryEntity.test(entity)) {
                    throw new StructurePlacer.ForeignContentException("cleanup found unknown entity or player asset: "
                            + net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()) + " " + entity.getUUID());
                }
            }
        }
        return regionIndex == regions.size();
    }

    public int ticketCount() { return tickets.size(); }
    @Override
    public void close() {
        for (ChunkPos chunk : tickets) { level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, id, true); }
        tickets.clear();
    }
}
