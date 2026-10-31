package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.platform.forge.entity.DungeonRewardChest;
import cn.saodg.platform.forge.block.RewardChestTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;

/** Center-first placement and a non-colliding rune halo; authored terrain is never carved. */
public final class RewardChestScene {
    public static BlockPos center(InstanceService.RuntimeRun run, Layout.PlacedRoom room) {
        var definition = run.snapshot.rooms().get(room.definitionId());
        int x = ((room.shape().width() - 1) * RoomGeometry.CELL_STRIDE + RoomGeometry.TEMPLATE_SIZE - 1) / 2;
        int z = ((room.shape().depth() - 1) * RoomGeometry.CELL_STRIDE + RoomGeometry.TEMPLATE_SIZE - 1) / 2;
        int y = StructurePlacer.world(run.record.slot, room, definition, definition.arrival()).getY();
        return new BlockPos(StructurePlacer.origin(run.record.slot, room).getX() + x, y,
                StructurePlacer.origin(run.record.slot, room).getZ() + z);
    }

    public static BlockPos place(InstanceService instances, InstanceService.RuntimeRun run, ServerLevel level, RewardChestTier tier) throws IOException {
        if (!level.dimension().equals(InstanceServiceDimension.KEY)) { throw new IOException("reward chest outside instance dimension"); }
        if (run.record.phase != cn.saodg.domain.run.RunPhase.SETTLING) { throw new IOException("reward chest before settlement"); }
        if (run.rewardChest != null) {
            if (run.rewardChestEntity != null && level.getEntity(run.rewardChestEntity) instanceof DungeonRewardChest chest
                    && run.record.id.equals(chest.runId())) { return run.rewardChest; }
            throw new IOException("registered reward chest entity missing");
        }
        var boss = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var center = center(run, boss);
        var candidates = new ArrayList<BlockPos>();
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                if (dx * dx + dz * dz > 36) { continue; }
                for (int dy : new int[] {0, 1, -1, 2, -2, 3, 4}) { candidates.add(center.offset(dx, dy, dz)); }
            }
        }
        candidates.sort(Comparator.<BlockPos>comparingInt(at -> (at.getX() - center.getX()) * (at.getX() - center.getX())
                + (at.getZ() - center.getZ()) * (at.getZ() - center.getZ())).thenComparingInt(at -> Math.abs(at.getY() - center.getY())));
        for (var at : candidates) {
            if (!level.hasChunkAt(at) || at.getY() < level.getMinBuildHeight() + 1 || at.getY() + 3 >= level.getMaxBuildHeight()) { continue; }
            var bounds = new AABB(at.getX() + .5 - DungeonRewardChest.PLACEMENT_WIDTH / 2, at.getY(), at.getZ() + .5 - DungeonRewardChest.PLACEMENT_WIDTH / 2,
                    at.getX() + .5 + DungeonRewardChest.PLACEMENT_WIDTH / 2, at.getY() + DungeonRewardChest.PLACEMENT_HEIGHT, at.getZ() + .5 + DungeonRewardChest.PLACEMENT_WIDTH / 2);
            boolean clear = true;
            for (var cell : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                    BlockPos.containing(bounds.maxX - .001, bounds.maxY - .001, bounds.maxZ - .001))) {
                var room = instances.encounters().roomAt(run, cell);
                if (!level.hasChunkAt(cell) || room == null || room.index() != boss.index() || !level.getBlockState(cell).isAir()
                        || level.getBlockEntity(cell) != null || cell.getY() == at.getY()
                        && !level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP)) { clear = false; break; }
            }
            if (!clear || !level.noCollision(bounds) || !level.getEntities((net.minecraft.world.entity.Entity) null, bounds,
                    entity -> !entity.isRemoved() && !entity.isSpectator()
                            && (entity instanceof net.minecraft.world.entity.LivingEntity || entity.blocksBuilding || entity instanceof DungeonRewardChest)).isEmpty()) { continue; }
            var arrival = StructurePlacer.world(run.record.slot, boss, run.snapshot.rooms().get(boss.definitionId()), run.snapshot.rooms().get(boss.definitionId()).arrival());
            Direction facing = arrival.getX() == at.getX() && arrival.getZ() == at.getZ() ? Direction.NORTH
                    : Direction.getNearest(arrival.getX() - at.getX(), 0, arrival.getZ() - at.getZ());
            var chest = SaodgRegistries.REWARD_CHEST_ENTITY.get().create(level);
            if (chest == null) { throw new IOException("reward chest entity factory unavailable"); }
            chest.bind(run.record.id, tier); chest.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, facing.toYRot(), 0);
            if (!level.addFreshEntity(chest)) { throw new IOException("reward chest entity insertion rejected"); }
            run.rewardChestEntity = chest.getUUID();
            reveal(level, at, tier);
            return at;
        }
        throw new IOException("no safe reward chest position near boss room center");
    }

    public static DustParticleOptions color(RewardChestTier tier) {
        return new DustParticleOptions(switch (tier) {
            case COMMON -> new Vector3f(.15F, .85F, 1F);
            case FINE -> new Vector3f(.3F, 1F, .55F);
            case TREASURED -> new Vector3f(1F, .72F, .18F);
        }, 1.15F);
    }

    private static void reveal(ServerLevel level, BlockPos at, RewardChestTier tier) {
        for (int i = 0; i < 48; i++) {
            double angle = i * Math.PI / 24;
            level.sendParticles(color(tier), at.getX() + .5 + Math.cos(angle) * 2.97, at.getY() + .12,
                    at.getZ() + .5 + Math.sin(angle) * 2.97, 1, 0, .025, 0, 0);
        }
        level.sendParticles(ParticleTypes.END_ROD, at.getX() + .5, at.getY() + 1.2, at.getZ() + .5, 28, .45, .7, .45, .035);
        level.playSound(null, at, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1F, .7F);
    }

    /** Client-local decoration avoids permanent entities, shared inventories and continuous server particle packets. */
    public static void animate(Level level, BlockPos at, RewardChestTier tier) { animate(level, at, tier, 1); }
    public static void animate(Level level, BlockPos at, RewardChestTier tier, float scale) {
        double halo = scale > 1 ? 1.8 : 1;
        double phase = level.getGameTime() * .035;
        for (int i = 0; i < 4; i++) {
            double angle = phase + i * Math.PI / 2;
            level.addParticle(color(tier), at.getX() + .5 + Math.cos(angle) * 1.65 * halo, at.getY() + .12,
                    at.getZ() + .5 + Math.sin(angle) * 1.65 * halo, 0, .005, 0);
            level.addParticle(color(tier), at.getX() + .5 + Math.cos(-angle) * .7 * scale, at.getY() + (1.1 + (Math.sin(angle * 2) + 1) * .35) * scale,
                    at.getZ() + .5 + Math.sin(-angle) * .7 * scale, 0, .012, 0);
        }
        level.addParticle(ParticleTypes.END_ROD, at.getX() + .5, at.getY() + 1.2 * scale, at.getZ() + .5, 0, .025, 0);
    }

    private RewardChestScene() {}
}
