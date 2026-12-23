package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Walkable tops under a zone, sampled once when the cue arrives. Drawing on real block tops keeps stairs, slabs and
 * ledges readable where a flat disc would sink into the floor or float above it. Coordinates are relative to the origin.
 */
final class GroundPatches {
    /** Room outside the hit area for edge glow and the impact ring. */
    static final double MARGIN = 1.6;
    /** Matches the vertical tolerance of the server's hit tests. */
    private static final double REACH = 2.5;
    private static final double LIFT = .012;
    record Patch(float minX, float minZ, float maxX, float maxZ, float y) {}

    private final List<Patch> patches = new ArrayList<>();
    private final Map<Long, Float> heights = new HashMap<>();
    private final Map<Long, List<Patch>> columns = new HashMap<>();
    private final Vec3 origin;

    private GroundPatches(Vec3 origin) { this.origin = origin; }
    List<Patch> patches() { return patches; }
    /** Tops in one block column, counted in blocks from the column that holds the origin. */
    List<Patch> column(int stepX, int stepZ) { return columns.getOrDefault(BlockPos.asLong((int) Math.floor(origin.x) + stepX, 0, (int) Math.floor(origin.z) + stepZ), List.of()); }
    /** Offset of the origin inside its own block, to turn a relative coordinate into a {@link #column} step. */
    double insideX() { return origin.x - Math.floor(origin.x); }
    double insideZ() { return origin.z - Math.floor(origin.z); }
    /** Ground height below a relative point; zero (the attack's own floor) where nothing was sampled. */
    float height(double x, double z) {
        return heights.getOrDefault(BlockPos.asLong((int) Math.floor(origin.x + x), 0, (int) Math.floor(origin.z + z)), 0F);
    }

    static GroundPatches sample(Level level, Entity viewer, CombatEffect effect) {
        var result = new GroundPatches(effect.origin()); var origin = effect.origin(); var zone = effect.zone();
        double range = (zone.shape() == AttackZone.Shape.LANE ? Math.hypot(zone.extent(), zone.width()) : zone.extent()) + MARGIN;
        var eye = origin.add(0, .5, 0);
        for (int x = (int) Math.floor(origin.x - range); x <= Math.floor(origin.x + range); x++) {
            for (int z = (int) Math.floor(origin.z - range); z <= Math.floor(origin.z + range); z++) {
                double dx = x + .5 - origin.x, dz = z + .5 - origin.z;
                // .71 is half a block's diagonal: keep every column the zone or its glow can touch.
                if (zone.distance(dz * effect.facingX() - dx * effect.facingZ(), dx * effect.facingX() + dz * effect.facingZ()) > MARGIN + .71) { continue; }
                result.column(level, viewer, eye, x, z);
            }
        }
        return result;
    }
    private void column(Level level, Entity viewer, Vec3 eye, int x, int z) {
        var at = new BlockPos.MutableBlockPos(); int found = Integer.MIN_VALUE; double best = Double.MAX_VALUE;
        for (int y = (int) Math.floor(origin.y + REACH); y >= Math.floor(origin.y - REACH) - 1; y--) {
            at.set(x, y, z); var state = level.getBlockState(at);
            var solid = state.getCollisionShape(level, at); if (solid.isEmpty()) { continue; }
            double top = y + solid.max(net.minecraft.core.Direction.Axis.Y) - origin.y;
            if (Math.abs(top) > REACH || Math.abs(top) >= best) { continue; }
            at.set(x, y + 1, z); if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) { continue; }
            best = Math.abs(top); found = y;
        }
        if (found == Integer.MIN_VALUE) { return; }
        at.set(x, found, z);
        double top = 0; var boxes = level.getBlockState(at).getShape(level, at).toAabbs(); if (boxes.isEmpty()) { return; }
        for (var box : boxes) { top = Math.max(top, box.maxY); }
        if (!reachable(level, viewer, eye, x, found + top, z)) { return; }
        heights.put(BlockPos.asLong(x, 0, z), (float) (found + top - origin.y));
        var tops = new ArrayList<Patch>();
        for (var box : boxes) {
            tops.add(new Patch((float) (x + box.minX - origin.x), (float) (z + box.minZ - origin.z),
                    (float) (x + box.maxX - origin.x), (float) (z + box.maxZ - origin.z), (float) (found + box.maxY - origin.y + LIFT)));
        }
        patches.addAll(tops); columns.put(BlockPos.asLong(x, 0, z), tops);
    }
    /** Attacks do not pass through walls. A column counts if any part of a player standing there could be reached. */
    private static boolean reachable(Level level, Entity viewer, Vec3 eye, int x, double y, int z) {
        double[][] samples = {{.5, .5}, {.1, .1}, {.9, .1}, {.1, .9}, {.9, .9}};
        for (double[] sample : samples) {
            var target = new Vec3(x + sample[0], y + 1.62, z + sample[1]);
            if (level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() == HitResult.Type.MISS) { return true; }
        }
        return false;
    }
}
