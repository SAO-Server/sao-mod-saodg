package cn.saodg.platform.forge;

import cn.saodg.domain.layout.Port;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** One physical vocabulary for generated ports and later door updates. */
public final class DoorwayBlocks {
    public static BlockState state(Port port, BlockPos origin, BlockPos position, boolean connected, boolean closed, boolean boss, boolean wither) {
        if (!connected) { return Blocks.STONE_BRICKS.defaultBlockState(); }
        if (!closed) { return Blocks.AIR.defaultBlockState(); }
        if (wither) { return Blocks.COAL_BLOCK.defaultBlockState(); }
        boolean center = position.getX() == origin.getX() + (port.min().x() + port.max().x()) / 2
                && position.getZ() == origin.getZ() + (port.min().z() + port.max().z()) / 2 && position.getY() == origin.getY() + port.min().y() + 1;
        if (center && boss) { return Blocks.CRYING_OBSIDIAN.defaultBlockState(); }
        return Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
    }
    public static boolean ownedDoorState(BlockState state) {
        return state.isAir() || state.is(Blocks.BARRIER) || state.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
                || state.is(Blocks.COAL_BLOCK) || state.is(Blocks.GILDED_BLACKSTONE) || state.is(Blocks.CRYING_OBSIDIAN);
    }
    private DoorwayBlocks() {}
}
