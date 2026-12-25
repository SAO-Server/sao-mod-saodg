package cn.saodg.platform.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

import java.io.IOException;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import java.util.Random;
import java.util.function.Predicate;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.Layout;
import cn.saodg.infrastructure.content.DungeonContent;

/** Bounded local scatter around authored spawn anchors, retaining floor and room boundaries. */
public final class RoomSpawnPlacement {
    public record Spot(BlockPos position, int cellX, int cellZ) {}

    /** The entire entrance-side half of a rune room; the portal plane and rear are excluded.
     * Transform both the authored plane and facing, so quarter-turned rooms use the same rule. */
    public static Predicate<BlockPos> beforePortal(int slot, Layout.PlacedRoom room, DungeonContent.Room definition) {
        var scene = definition.portalScene();
        if (scene == null) { return pos -> true; }
        var plane = StructurePlacer.world(slot, room, definition, scene.cells().get(0));
        var facing = scene.facing().rotate(room.rotation());
        return pos -> (long) (pos.getX() - plane.getX()) * facing.dx
                + (long) (pos.getZ() - plane.getZ()) * facing.dz < 0;
    }

    /** One bounded survey per wave: authored elevations plus a regular grid in every occupied cell.
     * Never samples the missing quadrant of an L/T/cross or force-loads an unknown chunk. */
    public static List<Spot> survey(ServerLevel level, int slot, Layout.PlacedRoom room, DungeonContent.Room definition) {
        Map<BlockPos, Spot> spots = new LinkedHashMap<>();
        var beforePortal = beforePortal(slot, room, definition);
        int top = Math.min(definition.height() - 3,
                Math.max(definition.doorY(), definition.spawns().stream().mapToInt(Point::y).max().orElse(definition.doorY())) + 2);
        var cells = definition.shape().cells().stream().sorted(java.util.Comparator.comparingInt(cn.saodg.domain.layout.Cell::x)
                .thenComparingInt(cn.saodg.domain.layout.Cell::z)).toList();
        for (var cell : cells) {
            for (int x = 6; x < definition.shape().cellSize(); x += 12) { for (int z = 6; z < definition.shape().cellSize(); z += 12) {
                for (int y = 2; y <= top; y++) { add(level, slot, room, definition, new Point(cell.x() * definition.shape().cellSize() + x, y, cell.z() * definition.shape().cellSize() + z), beforePortal, spots); }
            } }
        }
        // Narrow balconies and stairs may lie between grid columns.
        for (Point anchor : definition.spawns()) {
            for (int dx = -6; dx <= 6; dx++) { for (int dz = -6; dz <= 6; dz++) {
                add(level, slot, room, definition, new Point(anchor.x() + dx, anchor.y(), anchor.z() + dz), beforePortal, spots);
            } }
        }
        return List.copyOf(spots.values());
    }

    private static void add(ServerLevel level, int slot, Layout.PlacedRoom room, DungeonContent.Room definition,
                            Point local, Predicate<BlockPos> beforePortal, Map<BlockPos, Spot> spots) {
        if (!definition.shape().contains(local, definition.shape().cellSize(), definition.height())) { return; }
        BlockPos pos = StructurePlacer.world(slot, room, definition, local);
        if (!beforePortal.test(pos) || spots.containsKey(pos) || !level.hasChunkAt(pos)
                || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)
                || !ReturnLocation.safe(level, pos.getX() + .5, pos.getY(), pos.getZ() + .5)) { return; }
        spots.put(pos, new Spot(pos, local.x() / definition.shape().cellSize(), local.z() / definition.shape().cellSize()));
    }

    /** Least occupied cell first, then farthest from existing bodies. Ranged slots prefer upper floors. */
    public static BlockPos chooseDistributed(ServerLevel level, Mob enemy, List<Spot> survey, boolean ranged, Random random,
                                             Predicate<BlockPos> inRoom, List<Mob> prepared, List<Spot> occupied) throws IOException {
        return chooseDistributed(level, enemy, survey, ranged, random, inRoom, prepared, occupied,
                cn.saodg.domain.encounter.SpawnPlacementPolicy.LEGACY, List.of());
    }

    public static BlockPos chooseDistributed(ServerLevel level, Mob enemy, List<Spot> survey, boolean ranged, Random random,
                                             Predicate<BlockPos> inRoom, List<Mob> prepared, List<Spot> occupied,
                                             cn.saodg.domain.encounter.SpawnPlacementPolicy policy,
                                             List<net.minecraft.world.phys.Vec3> players) throws IOException {
        var candidates = new ArrayList<>(survey); Collections.shuffle(candidates, random);
        int low = survey.stream().mapToInt(s -> s.position().getY()).min().orElse(0);
        var cellCounts = new java.util.HashMap<cn.saodg.domain.layout.Cell, Integer>();
        for (var spot : occupied) { cellCounts.merge(new cn.saodg.domain.layout.Cell(spot.cellX(), spot.cellZ()), 1, Integer::sum); }
        Spot best = null; double bestScore = -Double.MAX_VALUE;
        for (Spot spot : candidates) {
            if (!safe(level, enemy, spot.position(), inRoom, prepared, policy.bodySpacing())) { continue; }
            if (!inRoom.test(BlockPos.containing(enemy.getX(), enemy.getBoundingBox().maxY, enemy.getZ()))) { continue; }
            int inCell = cellCounts.getOrDefault(new cn.saodg.domain.layout.Cell(spot.cellX(), spot.cellZ()), 0);
            double separation = 1024;
            if (!prepared.isEmpty()) {
                separation = Double.POSITIVE_INFINITY;
                for (var other : prepared) { separation = Math.min(separation, other.distanceToSqr(enemy)); }
            }
            double nearestPlayer = Double.POSITIVE_INFINITY;
            for (var player : players) { nearestPlayer = Math.min(nearestPlayer, enemy.distanceToSqr(player)); }
            double score = policy.score(inCell, separation, ranged && spot.position().getY() >= low + 3, nearestPlayer);
            if (score > bestScore) { bestScore = score; best = spot; }
        }
        if (best == null) { throw new IOException("no safe distributed spawn for " + enemy.getType()); }
        occupied.add(best);
        enemy.moveTo(best.position().getX() + .5, best.position().getY(), best.position().getZ() + .5, 180, 0);
        return best.position();
    }
    public static BlockPos choose(ServerLevel level, Mob enemy, BlockPos anchor, Random random,
                                  Predicate<BlockPos> inRoom, List<Mob> prepared) throws IOException {
        return choose(level, enemy, List.of(anchor), random, inRoom, prepared);
    }
    public static BlockPos choose(ServerLevel level, Mob enemy, List<BlockPos> anchors, Random random,
                                  Predicate<BlockPos> inRoom, List<Mob> prepared) throws IOException {
        if (anchors.isEmpty() || anchors.size() > 64) { throw new IOException("invalid spawn anchor budget"); }
        for (BlockPos anchor : anchors) {
            for (int attempt = 0; attempt < 96; attempt++) {
                var candidate = anchor.offset(random.nextInt(13) - 6, 0, random.nextInt(13) - 6);
                if (safe(level, enemy, candidate, inRoom, prepared)) { return candidate; }
            }
            // Random sampling can miss a narrow valid floor. Exhaust the same bounded
            // footprint before trying another authored anchor, without changing Y.
            for (int radius = 0; radius <= 6; radius++) {
                for (int dx = -radius; dx <= radius; dx++) { for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) { continue; }
                    var candidate = anchor.offset(dx, 0, dz);
                    if (safe(level, enemy, candidate, inRoom, prepared)) { return candidate; }
                } }
            }
        }
        throw new IOException("no safe enemy spawn near authored anchors " + anchors + "; entity=" + enemy.getType());
    }
    private static boolean safe(ServerLevel level, Mob enemy, BlockPos candidate, Predicate<BlockPos> inRoom, List<Mob> prepared) {
        return safe(level, enemy, candidate, inRoom, prepared, .15);
    }
    private static boolean safe(ServerLevel level, Mob enemy, BlockPos candidate, Predicate<BlockPos> inRoom, List<Mob> prepared, double spacing) {
        if (!inRoom.test(candidate) || !level.hasChunkAt(candidate)) { return false; }
        enemy.moveTo(candidate.getX() + .5, candidate.getY(), candidate.getZ() + .5, 180, 0);
        var box = enemy.getBoundingBox();
        for (double x : new double[]{box.minX, box.maxX}) { for (double z : new double[]{box.minZ, box.maxZ}) {
            var feet = BlockPos.containing(x, box.minY, z);
            if (!inRoom.test(feet) || !level.hasChunkAt(feet)
                    || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) { return false; }
        } }
        return ReturnLocation.safe(level, enemy.getX(), enemy.getY(), enemy.getZ()) && level.noCollision(enemy)
                && prepared.stream().noneMatch(other -> other.getBoundingBox().inflate(spacing).intersects(enemy.getBoundingBox()));
    }
    private RoomSpawnPlacement() {}
}
