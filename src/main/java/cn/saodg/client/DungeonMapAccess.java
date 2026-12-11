package cn.saodg.client;

import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Client map geometry shared by the standalone and pack UIs. */
@OnlyIn(Dist.CLIENT)
public final class DungeonMapAccess {
    public static boolean isDungeonId(ResourceLocation dimension) { return InstanceServiceDimension.isDungeonId(dimension); }
    public static int cellStride() { return RoomGeometry.CELL_STRIDE; }
    public static BlockPos cellOrigin(int slot, int cellX, int cellZ) { return StructurePlacer.cellOrigin(slot, cellX, cellZ); }

    private DungeonMapAccess() {}
}
