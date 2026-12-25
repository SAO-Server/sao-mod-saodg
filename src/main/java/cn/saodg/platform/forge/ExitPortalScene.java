package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Layout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** A furnishing placed inside the existing arena. It never carves the room or its boundary. */
public final class ExitPortalScene {
    private static final ResourceLocation TEMPLATE = new ResourceLocation("saodg", "structures/props/victory_exit.nbt");
    private record Cell(BlockPos local, BlockState state) {}
    public record Placement(BlockPos center, Set<BlockPos> aperture) {
        public Placement { center = center.immutable(); aperture = Set.copyOf(aperture); }
    }
    private final List<Cell> cells;

    private ExitPortalScene(List<Cell> cells) { this.cells = List.copyOf(cells); }

    private static ExitPortalScene load(ServerLevel level) throws IOException {
        var resource = level.getServer().getResourceManager().getResource(TEMPLATE).orElseThrow(() -> new IOException("missing victory gate template"));
        try (var input = resource.open()) {
            var tag = NbtIo.readCompressed(input);
            var size = tag.getList("size", Tag.TAG_INT);
            if (size.size() != 3 || size.getInt(0) != 13 || size.getInt(1) != 13 || size.getInt(2) != 7
                    || !tag.getList("entities", Tag.TAG_COMPOUND).isEmpty() || tag.contains("palettes")) {
                throw new IOException("invalid victory gate template");
            }
            var palette = new ArrayList<BlockState>();
            for (var value : tag.getList("palette", Tag.TAG_COMPOUND)) {
                var entry = (net.minecraft.nbt.CompoundTag) value;
                var id = new ResourceLocation(entry.getString("Name"));
                if (!id.getNamespace().equals("minecraft") || !net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(id)) {
                    throw new IOException("unregistered victory gate material");
                }
                var state = NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), entry);
                if (state.hasBlockEntity() || !state.getFluidState().isEmpty()) { throw new IOException("unsafe victory gate material"); }
                palette.add(state);
            }
            var cells = new ArrayList<Cell>(); var seen = new HashSet<BlockPos>(); int aperture = 0;
            for (var value : tag.getList("blocks", Tag.TAG_COMPOUND)) {
                var entry = (net.minecraft.nbt.CompoundTag) value; var pos = entry.getList("pos", Tag.TAG_INT);
                if (pos.size() != 3 || entry.contains("nbt") || entry.getInt("state") < 0 || entry.getInt("state") >= palette.size()) {
                    throw new IOException("invalid victory gate cell");
                }
                var at = new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2));
                if (at.getX() < 0 || at.getX() >= 13 || at.getY() < 0 || at.getY() >= 13 || at.getZ() < 0 || at.getZ() >= 7 || !seen.add(at)) {
                    throw new IOException("out of bounds or duplicate victory gate cell");
                }
                var state = palette.get(entry.getInt("state"));
                if (state.is(Blocks.CYAN_STAINED_GLASS)) { aperture++; }
                cells.add(new Cell(at.offset(-6, 0, -3), state));
            }
            if (seen.size() != 13 * 13 * 7 || aperture != 34) { throw new IOException("incomplete victory gate template"); }
            return new ExitPortalScene(cells);
        }
    }

    /** Returns the first statically valid 13x13x7 victory gate footprint (ignoring movable entities), or null if none. */
    static AABB reservedFootprint(InstanceService instances, InstanceService.RuntimeRun run, ServerLevel level, Layout.PlacedRoom boss) {
        var definition = run.snapshot.rooms().get(boss.definitionId());
        var arrival = StructurePlacer.world(run.record.slot, boss, definition, definition.arrival());
        var hub = RewardChestScene.center(run, boss);
        var forward = arrival.getX() == hub.getX() && arrival.getZ() == hub.getZ() ? Direction.NORTH
                : Direction.getNearest(hub.getX() - arrival.getX(), 0, hub.getZ() - arrival.getZ());
        for (int distance : new int[] {12, 16, 20, 10}) {
            for (var direction : List.of(forward, forward.getClockWise(), forward.getCounterClockWise(), forward.getOpposite())) {
                int dx = direction.getStepX(), dz = direction.getStepZ();
                var center = hub.offset(dx * distance, 0, dz * distance);
                var rotation = dx == 0 ? Rotation.NONE : Rotation.CLOCKWISE_90;
                boolean safe = true;
                for (int lx = -6; lx <= 6 && safe; lx++) {
                    for (int ly = 0; ly < 13 && safe; ly++) {
                        for (int lz = -3; lz <= 3; lz++) {
                            var at = center.offset(new BlockPos(lx, ly, lz).rotate(rotation));
                            var room = instances.encounters().roomAt(run, at);
                            if (!level.hasChunkAt(at) || room == null || room.index() != boss.index()
                                    || !level.getBlockState(at).isAir() || level.getBlockEntity(at) != null) { safe = false; break; }
                            if (ly == 0 && !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) { safe = false; break; }
                        }
                    }
                }
                if (safe) {
                    for (int step = 0; step <= distance - 4; step++) {
                        var at = hub.offset(dx * step, 0, dz * step);
                        if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty() || !level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty()
                                || !level.getBlockState(at).getFluidState().isEmpty() || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) { safe = false; break; }
                    }
                }
                if (!safe) { continue; }
                int halfX = dx == 0 ? 6 : 3, halfZ = dx == 0 ? 3 : 6;
                return new AABB(center.getX() - halfX, center.getY(), center.getZ() - halfZ,
                        center.getX() + halfX + 1, center.getY() + 13, center.getZ() + halfZ + 1);
            }
        }
        return null;
    }

    /** All candidates are preflighted before the first write; failure retains every original block. */
    public static Placement place(InstanceService instances, InstanceService.RuntimeRun run, ServerLevel level) throws IOException {
        if (run.exitPortal != null) { return run.exitPortal; }
        if (run.record.phase != cn.saodg.domain.run.RunPhase.SETTLING) { throw new IOException("victory gate before settlement"); }
        var boss = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var definition = run.snapshot.rooms().get(boss.definitionId());
        var arrival = StructurePlacer.world(run.record.slot, boss, definition, definition.arrival());
        var hub = RewardChestScene.center(run, boss);
        // Put the exit beyond the central reward area as seen from the entrance,
        // rather than offsetting farther toward the wall behind the arrival marker.
        var forward = arrival.getX() == hub.getX() && arrival.getZ() == hub.getZ() ? Direction.NORTH
                : Direction.getNearest(hub.getX() - arrival.getX(), 0, hub.getZ() - arrival.getZ());
        var scene = load(level);
        for (int distance : new int[] {12, 16, 20, 10}) {
            for (var direction : List.of(forward, forward.getClockWise(), forward.getCounterClockWise(), forward.getOpposite())) {
                int dx = direction.getStepX(), dz = direction.getStepZ();
                var center = hub.offset(dx * distance, 0, dz * distance);
                var rotation = dx == 0 ? Rotation.NONE : Rotation.CLOCKWISE_90;
                var writes = new LinkedHashMap<BlockPos, BlockState>(); var aperture = new HashSet<BlockPos>();
                boolean safe = true;
                for (var cell : scene.cells) {
                    var at = center.offset(cell.local.rotate(rotation));
                    var room = instances.encounters().roomAt(run, at);
                    if (!level.hasChunkAt(at) || room == null || room.index() != boss.index()
                            || !level.getBlockState(at).isAir() || level.getBlockEntity(at) != null) { safe = false; break; }
                    if (cell.local.getY() == 0 && !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP)) { safe = false; break; }
                    if (cell.state.isAir()) { continue; }
                    var state = cell.state.rotate(rotation);
                    if (state.is(Blocks.CYAN_STAINED_GLASS)) {
                        aperture.add(at);
                        state = SaodgRegistries.EXIT_PORTAL.get().defaultBlockState().setValue(cn.saodg.platform.forge.block.ExitPortalBlock.AXIS,
                                dx == 0 ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z);
                    } else if (!level.getEntities((net.minecraft.world.entity.Entity) null, new AABB(at), entity -> !entity.isRemoved()).isEmpty()) { safe = false; break; }
                    writes.put(at, state);
                }
                // The direct approach stays on the authored floor; the model supplies two half-steps at its edge.
                if (safe) {
                    for (int step = 0; step <= distance - 4; step++) {
                        var at = hub.offset(dx * step, 0, dz * step);
                        if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty() || !level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty()
                                || !level.getBlockState(at).getFluidState().isEmpty() || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP)) { safe = false; break; }
                    }
                }
                if (!safe) { continue; }
                var original = new LinkedHashMap<BlockPos, BlockState>();
                try {
                    for (var entry : writes.entrySet()) {
                        original.put(entry.getKey(), level.getBlockState(entry.getKey()));
                        if (!level.setBlock(entry.getKey(), entry.getValue(), 2 | 16)) { throw new IOException("victory gate placement rejected"); }
                    }
                } catch (Exception error) {
                    for (var entry : original.entrySet()) { level.setBlock(entry.getKey(), entry.getValue(), 2 | 16); }
                    throw new IOException("victory gate rolled back", error);
                }
                level.playSound(null, center, net.minecraft.sounds.SoundEvents.BEACON_ACTIVATE, net.minecraft.sounds.SoundSource.BLOCKS, .8F, 1.2F);
                return new Placement(center, aperture);
            }
        }
        throw new IOException("no unobstructed victory gate position in boss arena");
    }
}
