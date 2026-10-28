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
                || state.is(Blocks.COAL_BLOCK) || state.is(Blocks.GILDED_BLACKSTONE) || state.is(Blocks.CRYING_OBSIDIAN) || state.is(SaodgRegistries.BLOOD_PORTAL.get());
    }
    public static boolean portalCell(Port port, BlockPos origin, BlockPos position) {
        int horizontal = port.facing().dx == 0 ? position.getX() - origin.getX() : position.getZ() - origin.getZ();
        int middle = port.facing().dx == 0 ? (port.min().x() + port.max().x()) / 2 : (port.min().z() + port.max().z()) / 2;
        return horizontal >= middle && horizontal <= middle + 1 && position.getY() >= origin.getY() + port.min().y() && position.getY() <= origin.getY() + port.min().y() + 2;
    }
    public static BlockState portalState(Port port) {
        return SaodgRegistries.BLOOD_PORTAL.get().defaultBlockState().setValue(cn.saodg.platform.forge.block.BloodPortalBlock.AXIS,
                port.facing().dx == 0 ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z);
    }
    private DoorwayBlocks() {}
}
