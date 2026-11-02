package cn.saodg.platform.forge;

import cn.saodg.domain.layout.Port;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Samples only the authored wall beside an unused opening, never the live world. */
public final class DoorwayWallFill {
    private static final int MAX_DEPTH = 8;
    private static final int SAMPLE_WIDTH = 3;
    private final Port port;
    private final BlockPos origin;
    private final Map<BlockPos, BlockState> samples = new HashMap<>();

    public DoorwayWallFill(Port port, BlockPos origin) {
        this.port = port;
        this.origin = origin;
    }

    public void capture(BlockPos position, BlockState state) {
        int x = position.getX() - origin.getX() - port.min().x();
        int z = position.getZ() - origin.getZ() - port.min().z();
        int depth = -x * port.facing().dx - z * port.facing().dz;
        int tangent = port.facing().dx == 0 ? x : z;
        if (depth >= 0 && depth < MAX_DEPTH && tangent >= -SAMPLE_WIDTH && tangent < width() + SAMPLE_WIDTH
                && position.getY() >= origin.getY() + port.min().y() - 2
                && position.getY() <= origin.getY() + port.max().y() + 2) {
            samples.put(position, state);
        }
    }

    public List<StructurePlacer.Write> writes() {
        var result = new ArrayList<StructurePlacer.Write>();
        for (int y = port.min().y(); y <= port.max().y(); y++) {
            for (int depth = 0; depth < MAX_DEPTH; depth++) {
                BlockState left = side(depth, -1, y), right = side(depth, 1, y);
                // Stop at the inner face rather than extending a wall into room furnishings.
                if (depth > 0 && (left == null || right == null)) { break; }
                for (int tangent = 0; tangent < width(); tangent++) {
                    BlockPos at = position(depth, tangent, y);
                    BlockState existing = samples.get(at);
                    if (masonry(existing)) { continue; }
                    BlockState state = tangent * 2 < width() ? left : right;
                    if (state == null) { state = left == null ? right : left; }
                    if (state == null) {
                        for (int dy = 1; dy <= 2 && state == null; dy++) {
                            state = side(depth, tangent * 2 < width() ? -1 : 1, y + dy);
                            if (state == null) { state = side(depth, tangent * 2 < width() ? -1 : 1, y - dy); }
                        }
                    }
                    result.add(new StructurePlacer.Write(at, state == null ? Blocks.STONE_BRICKS.defaultBlockState() : state));
                }
            }
        }
        return result;
    }

    private BlockState side(int depth, int side, int y) {
        for (int distance = 1; distance <= SAMPLE_WIDTH; distance++) {
            var state = samples.get(position(depth, side < 0 ? -distance : width() - 1 + distance, y));
            if (masonry(state)) { return state; }
        }
        return null;
    }

    private int width() {
        return port.facing().dx == 0 ? port.max().x() - port.min().x() + 1 : port.max().z() - port.min().z() + 1;
    }

    private BlockPos position(int depth, int tangent, int y) {
        return origin.offset(port.min().x() - depth * port.facing().dx + (port.facing().dx == 0 ? tangent : 0),
                y, port.min().z() - depth * port.facing().dz + (port.facing().dx == 0 ? 0 : tangent));
    }

    private static boolean masonry(BlockState state) {
        return state != null && !state.hasBlockEntity() && state.getFluidState().isEmpty()
                && !(state.getBlock() instanceof FallingBlock)
                && Block.isShapeFullBlock(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }
}
