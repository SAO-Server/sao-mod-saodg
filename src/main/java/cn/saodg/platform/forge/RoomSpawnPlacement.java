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

    /** One bounded survey per wave: authored elevations plus a regular grid in every occupied cell.
     * Never samples the missing quadrant of an L/T/cross or force-loads an unknown chunk. */
    public static List<Spot> survey(ServerLevel level, int slot, Layout.PlacedRoom room, DungeonContent.Room definition) {
        Map<BlockPos, Spot> spots = new LinkedHashMap<>();
        int top = Math.min(definition.height() - 3,
                Math.max(definition.doorY(), definition.spawns().stream().mapToInt(Point::y).max().orElse(definition.doorY())) + 2);
        var cells = definition.shape().cells().stream().sorted(java.util.Comparator.comparingInt(cn.saodg.domain.layout.Cell::x)
                .thenComparingInt(cn.saodg.domain.layout.Cell::z)).toList();
        for (var cell : cells) {
            for (int x = 6; x < 48; x += 12) { for (int z = 6; z < 48; z += 12) {
                for (int y = 2; y <= top; y++) { add(level, slot, room, definition, new Point(cell.x() * 48 + x, y, cell.z() * 48 + z), spots); }
            } }
        }
        // Narrow balconies and stairs may lie between grid columns.
        for (Point anchor : definition.spawns()) {
            for (int dx = -6; dx <= 6; dx++) { for (int dz = -6; dz <= 6; dz++) {
                add(level, slot, room, definition, new Point(anchor.x() + dx, anchor.y(), anchor.z() + dz), spots);
            } }
        }
        return List.copyOf(spots.values());
    }

    private static void add(ServerLevel level, int slot, Layout.PlacedRoom room, DungeonContent.Room definition,
                            Point local, Map<BlockPos, Spot> spots) {
        if (!definition.shape().contains(local, 48, definition.height())) { return; }
        BlockPos pos = StructurePlacer.world(slot, room, definition, local);
        if (spots.containsKey(pos) || !level.hasChunkAt(pos)
                || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)
                || !ReturnLocation.safe(level, pos.getX() + .5, pos.getY(), pos.getZ() + .5)) { return; }
        spots.put(pos, new Spot(pos, local.x() / 48, local.z() / 48));
    }

    /** Least occupied cell first, then farthest from existing bodies. Ranged slots prefer upper floors. */
    public static BlockPos chooseDistributed(ServerLevel level, Mob enemy, List<Spot> survey, boolean ranged, Random random,
                                             Predicate<BlockPos> inRoom, List<Mob> prepared, List<Spot> occupied) throws IOException {
        var candidates = new ArrayList<>(survey); Collections.shuffle(candidates, random);
        int low = survey.stream().mapToInt(s -> s.position().getY()).min().orElse(0);
        Spot best = null; double bestScore = -Double.MAX_VALUE;
        for (Spot spot : candidates) {
            if (!safe(level, enemy, spot.position(), inRoom, prepared)) { continue; }
            if (!inRoom.test(BlockPos.containing(enemy.getX(), enemy.getBoundingBox().maxY, enemy.getZ()))) { continue; }
            long inCell = occupied.stream().filter(other -> other.cellX() == spot.cellX() && other.cellZ() == spot.cellZ()).count();
            double separation = prepared.stream().mapToDouble(other -> other.position().distanceToSqr(enemy.position())).min().orElse(1024);
            double elevation = ranged && spot.position().getY() >= low + 3 ? 10_000_000 : 0;
            double score = elevation - inCell * 1_000_000 + Math.min(10000, separation);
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
        if (!inRoom.test(candidate) || !level.hasChunkAt(candidate)) { return false; }
        enemy.moveTo(candidate.getX() + .5, candidate.getY(), candidate.getZ() + .5, 180, 0);
        var box = enemy.getBoundingBox();
        for (double x : new double[]{box.minX, box.maxX}) { for (double z : new double[]{box.minZ, box.maxZ}) {
            var feet = BlockPos.containing(x, box.minY, z);
            if (!inRoom.test(feet) || !level.hasChunkAt(feet)
                    || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) { return false; }
        } }
        return ReturnLocation.safe(level, enemy.getX(), enemy.getY(), enemy.getZ()) && level.noCollision(enemy)
                && prepared.stream().noneMatch(other -> other.getBoundingBox().inflate(.15).intersects(enemy.getBoundingBox()));
    }
    private RoomSpawnPlacement() {}
}
