package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.reward.RewardChestLayout;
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

    public record Placement(net.minecraft.world.phys.Vec3 position, RewardChestTier tier, float yaw) {}

    public static BlockPos place(InstanceService instances, InstanceService.RuntimeRun run, ServerLevel level, RewardChestTier tier) throws IOException {
        return place(instances, run, level, java.util.List.of(tier));
    }

    /** Preflight four inward-facing corners and an optional center, then insert all boxes or roll back. */
    public static BlockPos place(InstanceService instances, InstanceService.RuntimeRun run, ServerLevel level,
                                 java.util.List<RewardChestTier> requested) throws IOException {
        if (!InstanceServiceDimension.isDungeon(level.dimension())) { throw new IOException("reward chest outside instance dimension"); }
        if (run.record.phase != cn.saodg.domain.run.RunPhase.SETTLING) { throw new IOException("reward chest before settlement"); }
        var tiers = requested.stream().distinct().sorted().toList();
        if (tiers.isEmpty()) { throw new IOException("no unlocked reward chest tiers"); }
        if (run.rewardChest != null) {
            if (!run.rewardChests.isEmpty() && run.rewardChests.entrySet().stream().allMatch(entry ->
                    level.getEntity(entry.getKey()) instanceof DungeonRewardChest chest && run.record.id.equals(chest.runId())
                            && entry.getValue().position().distanceToSqr(chest.position()) < .001 && entry.getValue().tier() == chest.tier()
                            && Math.abs(net.minecraft.util.Mth.wrapDegrees(chest.getYRot() - entry.getValue().yaw())) < .001)
                    && run.rewardChests.values().stream().map(Placement::tier).sorted().toList().equals(tiers)) { return run.rewardChest; }
            throw new IOException("registered reward chest entity missing or changed");
        }
        var boss = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
        var center = center(run, boss);
        var arrival = StructurePlacer.world(run.record.slot, boss, run.snapshot.rooms().get(boss.definitionId()), run.snapshot.rooms().get(boss.definitionId()).arrival());
        Direction facing = arrival.getX() == center.getX() && arrival.getZ() == center.getZ() ? Direction.NORTH
                : Direction.getNearest(arrival.getX() - center.getX(), 0, arrival.getZ() - center.getZ());
        var candidates = new ArrayList<BlockPos>();
        for (int dx = -6; dx <= 6; dx++) { for (int dz = -6; dz <= 6; dz++) {
            if (dx * dx + dz * dz > 36) { continue; }
            for (int dy : new int[] {0, 1, -1, 2, -2, 3, 4}) { candidates.add(center.offset(dx, dy, dz)); }
        } }
        candidates.sort(Comparator.<BlockPos>comparingInt(at -> (at.getX() - center.getX()) * (at.getX() - center.getX())
                + (at.getZ() - center.getZ()) * (at.getZ() - center.getZ())).thenComparingInt(at -> Math.abs(at.getY() - center.getY())));
        for (var at : candidates) {
            var group = new ArrayList<Placement>();
            for (var tier : tiers) {
                var slot = RewardChestLayout.slot(tier.ordinal(), facing.toYRot());
                group.add(new Placement(net.minecraft.world.phys.Vec3.atBottomCenterOf(at)
                        .add(slot.x(), 0, slot.z()), tier, slot.yaw()));
            }
            if (group.stream().anyMatch(value -> !safe(instances, run, level, boss, value))) { continue; }
            var inserted = new ArrayList<DungeonRewardChest>();
            try {
                for (var value : group) {
                    var chest = SaodgRegistries.REWARD_CHEST_ENTITY.get().create(level);
                    if (chest == null) { throw new IOException("reward chest entity factory unavailable"); }
                    chest.bind(run.record.id, value.tier());
                    chest.moveTo(value.position().x, value.position().y, value.position().z, value.yaw(), 0);
                    if (!level.addFreshEntity(chest)) { throw new IOException("reward chest entity insertion rejected"); }
                    inserted.add(chest);
                }
            } catch (Exception error) {
                inserted.forEach(DungeonRewardChest::discard);
                throw new IOException("reward chest group insertion failed", error);
            }
            run.rewardChests.clear();
            for (int i = 0; i < inserted.size(); i++) { run.rewardChests.put(inserted.get(i).getUUID(), group.get(i)); }
            var primary = inserted.get(inserted.size() - 1);
            run.rewardChestEntity = primary.getUUID();
            run.rewardChest = primary.blockPosition();
            for (var chest : inserted) { reveal(level, chest.position(), chest.tier()); }
            return run.rewardChest;
        }
        throw new IOException("no safe reward chest group position near boss room center");
    }

    private static boolean safe(InstanceService instances, InstanceService.RuntimeRun run, ServerLevel level,
                                Layout.PlacedRoom boss, Placement placement) {
        var at = placement.position();
        double half = placement.tier().scale() * .85;
        var bounds = new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + placement.tier().scale() * 1.7, at.z + half);
        if (bounds.minY < level.getMinBuildHeight() + 1 || bounds.maxY >= level.getMaxBuildHeight()) { return false; }
        for (var cell : BlockPos.betweenClosed(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX - .001, bounds.maxY - .001, bounds.maxZ - .001))) {
            var room = instances.encounters().roomAt(run, cell);
            if (!level.hasChunkAt(cell) || room == null || room.index() != boss.index() || !level.getBlockState(cell).isAir()
                    || level.getBlockEntity(cell) != null || cell.getY() == (int) at.y
                    && !level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP)) { return false; }
        }
        return level.noCollision(bounds) && level.getEntities((net.minecraft.world.entity.Entity) null, bounds,
                entity -> !entity.isRemoved() && !entity.isSpectator()
                        && (entity instanceof net.minecraft.world.entity.LivingEntity || entity.blocksBuilding || entity instanceof DungeonRewardChest)).isEmpty();
    }

    public static DustParticleOptions color(RewardChestTier tier) {
        int color = tier.color();
        return new DustParticleOptions(new Vector3f(((color >> 16) & 255) / 255F, ((color >> 8) & 255) / 255F, (color & 255) / 255F), 1.15F);
    }

    private static void reveal(ServerLevel level, net.minecraft.world.phys.Vec3 at, RewardChestTier tier) {
        // The client draws the ring itself; two packets are enough for the sparks, down from 49 per chest.
        level.sendParticles(color(tier), at.x, at.y + .3, at.z, 18 + tier.ordinal() * 6, tier.scale() * .5, .15, tier.scale() * .5, 0);
        level.sendParticles(ParticleTypes.END_ROD, at.x, at.y + 1.1, at.z, 10 + tier.ordinal() * 6, .35, .5, .35, .04);
        // Each tier has its own note of one pentatonic scale: a full reveal lands as a chord, and rarer chests ring higher.
        level.playSound(null, BlockPos.containing(at), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1F, new float[] {.70F, .786F, .882F, 1.049F, 1.177F}[tier.ordinal()]);
    }

    /** Client-local decoration avoids permanent entities, shared inventories and continuous server particle packets. */
    public static void animate(Level level, BlockPos at, RewardChestTier tier) { animate(level, at, tier, 1); }
    public static void animate(Level level, BlockPos at, RewardChestTier tier, float scale) {
        animate(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(at), tier, scale);
    }
    public static void animate(Level level, net.minecraft.world.phys.Vec3 at, RewardChestTier tier, float scale) {
        double halo = scale * .55;
        double phase = level.getGameTime() * .035;
        for (int i = 0; i < 4; i++) {
            double angle = phase + i * Math.PI / 2;
            level.addParticle(color(tier), at.x + Math.cos(angle) * 1.65 * halo, at.y + .12,
                    at.z + Math.sin(angle) * 1.65 * halo, 0, .005, 0);
            level.addParticle(color(tier), at.x + Math.cos(-angle) * .7 * scale, at.y + (1.1 + (Math.sin(angle * 2) + 1) * .35) * scale,
                    at.z + Math.sin(-angle) * .7 * scale, 0, .012, 0);
        }
        level.addParticle(ParticleTypes.END_ROD, at.x, at.y + 1.2 * scale, at.z, 0, .025, 0);
    }

    private RewardChestScene() {}
}
