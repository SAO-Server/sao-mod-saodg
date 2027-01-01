package cn.saodg.client.combat;

import cn.saodg.platform.forge.network.CombatEffect;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Lays flat quads, given in an attack's own frame, onto the sampled floor. Each is cut along block edges and placed on the
 * top it lies over, so shapes built from vanilla geometry follow stairs and slabs exactly like the zone shader does.
 */
final class Drape {
    private static final int LIMIT = 12;
    private final BufferBuilder out;
    private final Matrix4f matrix;
    private final CombatEffect effect;
    private final GroundPatches ground;
    private final double baseX, baseY, baseZ;
    private double[] x = new double[LIMIT], z = new double[LIMIT], a = new double[LIMIT], nextX = new double[LIMIT], nextZ = new double[LIMIT], nextA = new double[LIMIT];
    private Vector3f color = new Vector3f(1, 1, 1);
    private float opacity = 1;

    Drape(BufferBuilder out, Matrix4f matrix, Vec3 camera, CombatCue cue) {
        this.out = out; this.matrix = matrix; effect = cue.effect; ground = cue.ground;
        baseX = effect.origin().x - camera.x; baseY = effect.origin().y - camera.y; baseZ = effect.origin().z - camera.z;
    }
    Drape tint(Vector3f color, float opacity) { this.color = color; this.opacity = opacity; return this; }

    /** Corners in order, each as side, along and alpha. */
    void quad(double as, double aa, double al, double bs, double ba, double bl, double cs, double ca, double cl, double ds, double da, double dl) {
        if (Math.max(Math.max(al, bl), Math.max(cl, dl)) * opacity <= .003) { return; }
        double fx = effect.facingX(), fz = effect.facingZ();
        double[] side = {as, bs, cs, ds}, along = {aa, ba, ca, da}, alpha = {al, bl, cl, dl}, px = new double[4], pz = new double[4];
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            px[i] = fx * along[i] - fz * side[i]; pz[i] = fz * along[i] + fx * side[i];
            minX = Math.min(minX, px[i]); maxX = Math.max(maxX, px[i]); minZ = Math.min(minZ, pz[i]); maxZ = Math.max(maxZ, pz[i]);
        }
        int fromX = (int) Math.floor(minX + ground.insideX()), toX = (int) Math.floor(maxX + ground.insideX() - 1.0E-6);
        int fromZ = (int) Math.floor(minZ + ground.insideZ()), toZ = (int) Math.floor(maxZ + ground.insideZ() - 1.0E-6);
        for (int stepX = fromX; stepX <= toX; stepX++) { for (int stepZ = fromZ; stepZ <= toZ; stepZ++) {
            for (var patch : ground.column(stepX, stepZ)) {
                System.arraycopy(px, 0, x, 0, 4); System.arraycopy(pz, 0, z, 0, 4); System.arraycopy(alpha, 0, a, 0, 4);
                if (minX >= patch.minX() && maxX <= patch.maxX() && minZ >= patch.minZ() && maxZ <= patch.maxZ()) { emit(4, patch); continue; }
                int count = cut(4, 1, 0, patch.maxX()); count = cut(count, -1, 0, -patch.minX()); count = cut(count, 0, 1, patch.maxZ()); count = cut(count, 0, -1, -patch.minZ());
                if (count >= 3) { emit(count, patch); }
            }
        } }
    }
    /** Keeps the part of the polygon where x * nx + z * nz is at most {@code limit}. */
    private int cut(int count, double nx, double nz, double limit) {
        int kept = 0;
        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count; double from = x[i] * nx + z[i] * nz - limit, to = x[j] * nx + z[j] * nz - limit;
            if (from <= 0) { nextX[kept] = x[i]; nextZ[kept] = z[i]; nextA[kept++] = a[i]; }
            if (from < 0 && to > 0 || from > 0 && to < 0) {
                double t = from / (from - to); nextX[kept] = x[i] + (x[j] - x[i]) * t; nextZ[kept] = z[i] + (z[j] - z[i]) * t; nextA[kept++] = a[i] + (a[j] - a[i]) * t;
            }
        }
        double[] swap = x; x = nextX; nextX = swap; swap = z; z = nextZ; nextZ = swap; swap = a; a = nextA; nextA = swap;
        return kept;
    }
    private void emit(int count, GroundPatches.Patch patch) {
        float y = patch.y();
        for (int i = 1; i + 1 < count; i += 2) { vertex(0, y); vertex(i, y); vertex(i + 1, y); vertex(Math.min(i + 2, count - 1), y); }
        if (ground.steps().isEmpty()) { return; }
        for (var step : ground.steps(patch)) {
            // The clipped footprint already contains the segment on the edge of the upper tread.
            double[] across = step.dx() == 0 ? z : x, along = step.dx() == 0 ? x : z;
            for (int i = 0; i < count; i++) {
                int j = (i + 1) % count;
                if (Math.abs(across[i] - step.edge()) > 1E-5 || Math.abs(across[j] - step.edge()) > 1E-5) { continue; }
                int low = along[i] < along[j] ? i : j, high = low == i ? j : i;
                double from = Math.max(step.from(), along[low]), to = Math.min(step.to(), along[high]);
                if (to - from < 1E-5) { continue; }
                double slope = (a[high] - a[low]) / (along[high] - along[low]);
                double first = a[low] + slope * (from - along[low]), last = a[low] + slope * (to - along[low]);
                riser(step, (float) from, step.bottom(), first);
                riser(step, (float) to, step.bottom(), last);
                riser(step, (float) to, step.top(), last);
                riser(step, (float) from, step.top(), first);
            }
        }
    }
    private void riser(GroundPatches.Step step, float along, float y, double alpha) {
        out.vertex(matrix, (float) (baseX + step.x(along)), (float) (baseY + y), (float) (baseZ + step.z(along)))
                .color(color.x, color.y, color.z, (float) Math.max(0, Math.min(1, alpha * opacity))).endVertex();
    }
    private void vertex(int i, float y) {
        out.vertex(matrix, (float) (baseX + x[i]), (float) (baseY + y), (float) (baseZ + z[i])).color(color.x, color.y, color.z, (float) Math.max(0, Math.min(1, a[i] * opacity))).endVertex();
    }
}
