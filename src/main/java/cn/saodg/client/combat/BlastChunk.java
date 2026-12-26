package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A jagged rock torn out of the struck floor. No two have the same shape; each face is lit by where it points. */
class BlastChunk extends BlastChip {
    private static final int SINK_TICKS = 8;
    /** Rock, not cork: whatever a blow throws up is down again about eleven ticks later. In vanilla particle gravity. */
    static final float WEIGHT = 2.5F;
    /** Smaller chips raise no dust where they land. */
    private static final float DUSTY = .10F;
    /** Corner numbers of each face, anticlockwise from outside. Bit 1 is x, bit 2 is y, bit 4 is z. */
    private static final int[][] FACES = {{2, 6, 7, 3}, {0, 1, 5, 4}, {4, 5, 7, 6}, {1, 0, 2, 3}, {5, 1, 3, 7}, {0, 4, 6, 2}};
    private static final Vector3f SUN = new Vector3f(.42F, .82F, .38F).normalize();
    /** One flat side. @param u,v where its corners lie on the picture of the block, in its pixels  @param fresh broken open just now: paler than what was the floor */
    private record Side(Vector3f[] corners, float[] u, float[] v, boolean fresh) {}
    private final List<Side> sides = new ArrayList<>();
    private final float spinX, spinY, spinZ;
    private final CombatCue cue;
    private final float size;
    private float turned, before;
    private boolean landed;

    BlastChunk(ClientLevel level, CombatCue cue, Vec3 at, Vec3 velocity, BlockState state, BlockPos floor, float size) {
        super(level, at, velocity, state, floor); this.cue = cue; this.size = size; gravity = WEIGHT; setSize(size * .7F, size * .6F); setPos(at.x, at.y, at.z); shape(size * .62F, size * (.34F + .24F * random.nextFloat()), size * (.40F + .22F * random.nextFloat()));
        lifetime = 28 + random.nextInt(18); friction = .98F;
        spinX = (random.nextFloat() - .5F) * .75F; spinY = (random.nextFloat() - .5F) * .45F; spinZ = (random.nextFloat() - .5F) * .75F; turned = before = random.nextFloat() * 40;
    }
    /**
     * A block with every corner pushed in by a different amount, some of them almost to a point, and then two or three pieces knocked
     * off it. It shows the picture of the block at its own scale: stretched over a slab, four pixels of it would look like cardboard.
     */
    final void shape(float x, float y, float z) {
        var corners = new Vector3f[8]; float most = 0;
        for (int i = 0; i < 8; i++) { corners[i] = new Vector3f((i & 1) == 0 ? -x : x, (i & 2) == 0 ? -y : y, (i & 4) == 0 ? -z : z).mul(.42F + .58F * random.nextFloat(), .5F + .5F * random.nextFloat(), .42F + .58F * random.nextFloat()); most = Math.max(most, corners[i].get(corners[i].maxComponent()) * Math.signum(corners[i].get(corners[i].maxComponent()))); }
        List<Vector3f[]> solid = new ArrayList<>(); for (var face : FACES) { solid.add(new Vector3f[] {corners[face[0]], corners[face[1]], corners[face[2]], corners[face[3]]}); } int old = solid.size();
        for (int cut = 0, cuts = FxSettings.quality() == FxSettings.LIGHT ? 1 : 2 + random.nextInt(2); cut < cuts; cut++) {
            var corner = corners[random.nextInt(8)]; var way = new Vector3f(corner).add((random.nextFloat() - .5F) * x, (random.nextFloat() - .5F) * y, (random.nextFloat() - .5F) * z); if (way.lengthSquared() < 1.0E-8F) { continue; } way.normalize();
            solid = chipped(solid, way, way.dot(corner) * (.52F + .30F * random.nextFloat()));
        }
        // One pixel of the block stays one pixel, as far as its picture reaches.
        float scale = Math.min(16, 8 / most), left = 16 - 2 * most * scale, startU = left * random.nextFloat(), startV = left * random.nextFloat(); sides.clear();
        for (int i = 0; i < solid.size(); i++) {
            var face = solid.get(i); var normal = normal(face); int flat = normal.maxComponent(), across = flat == 0 ? 2 : 0, along = flat == 1 ? 2 : 1; var u = new float[face.length]; var v = new float[face.length];
            for (int k = 0; k < face.length; k++) { u[k] = Mth.clamp(startU + (face[k].get(across) + most) * scale, 0, 16); v[k] = Mth.clamp(startV + (most - face[k].get(along)) * scale, 0, 16); } sides.add(new Side(face, u, v, i >= old));
        }
    }
    /** What is left of a solid once everything beyond a plane is knocked off it. The sides it had come first, in their order, then the new one. */
    static List<Vector3f[]> chipped(List<Vector3f[]> solid, Vector3f way, float far) {
        List<Vector3f[]> left = new ArrayList<>(); List<Vector3f> rim = new ArrayList<>();
        for (var face : solid) {
            List<Vector3f> kept = new ArrayList<>();
            for (int i = 0; i < face.length; i++) {
                var from = face[i]; var to = face[(i + 1) % face.length]; float a = way.dot(from) - far, b = way.dot(to) - far; if (a <= 0) { kept.add(from); } if (a <= 0 == b <= 0) { continue; }
                // Always worked out from the same end, so that both sides at this edge get the very same corner.
                var crossing = a <= 0 ? new Vector3f(from).lerp(to, a / (a - b)) : new Vector3f(to).lerp(from, b / (b - a)); kept.add(crossing); rim.add(crossing);
            }
            left.add(kept.toArray(Vector3f[]::new));
        }
        if (rim.size() < 3) { return solid; } var middle = new Vector3f(); for (var corner : rim) { middle.add(corner); } middle.div(rim.size());
        var right = new Vector3f(way).cross(Math.abs(way.y) < .9F ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0)).normalize(); var up = new Vector3f(way).cross(right);
        rim.sort(Comparator.comparingDouble(corner -> { var out = new Vector3f(corner).sub(middle); return Math.atan2(out.dot(up), out.dot(right)); })); left.add(rim.toArray(Vector3f[]::new)); return left;
    }
    /** Outwards, for corners that go anticlockwise as seen from there. Its length is twice the area. */
    static Vector3f normal(Vector3f[] face) { var sum = new Vector3f(); for (int i = 0; i < face.length; i++) { sum.add(new Vector3f(face[i]).cross(face[(i + 1) % face.length])); } return sum; }
    @Override public void tick() {
        super.tick(); before = turned; if (!onGround) { turned++; } else if (!landed) { landed = true; if (size > DUSTY) { settle(new Vec3(x, y, z)); } }
    }
    final void settle(Vec3 at) { CombatEffectsClient.settle(level, cue, at, size); }
    @Override public void render(VertexConsumer out, Camera camera, float partial) {
        float turn = Mth.lerp(partial, before, turned), left = Math.min(1, (lifetime - age - partial) / SINK_TICKS);
        solid(out, camera, partial, new Quaternionf().rotationXYZ(turn * spinX, turn * spinY, turn * spinZ), Math.max(0, left), new Vector3f(0, bbHeight / 2, 0));
    }
    final void solid(VertexConsumer out, Camera camera, float partial, Quaternionf spin, float size, Vector3f middle) {
        var eye = camera.getPosition(); float x = (float) (Mth.lerp(partial, xo, this.x) - eye.x) + middle.x, y = (float) (Mth.lerp(partial, yo, this.y) - eye.y) + middle.y, z = (float) (Mth.lerp(partial, zo, this.z) - eye.z) + middle.z; int light = getLightColor(partial);
        for (var side : sides) {
            int count = side.corners().length; if (count < 3) { continue; } var at = new Vector3f[count]; for (int i = 0; i < count; i++) { at[i] = new Vector3f(side.corners()[i]).mul(size).rotate(spin); }
            var normal = normal(at); if (normal.lengthSquared() < 1.0E-12F) { continue; } normal.normalize();
            // Far more contrast than block shading: a dark side, a lit side and, while it lasts, warm light from the blow below.
            float lit = (.30F + .74F * Math.max(0, normal.dot(SUN)) + .14F * Math.max(0, -normal.y) * Math.max(0, 1 - age / 2.5F)) * (side.fresh() ? 1.14F : 1);
            for (int i = 1; i + 1 < count; i += 2) { int last = Math.min(i + 2, count - 1); for (int k : new int[] {0, i, i + 1, last}) { out.vertex(x + at[k].x, y + at[k].y, z + at[k].z).uv(sprite.getU(side.u()[k]), sprite.getV(side.v()[k])).color(Math.min(1, rCol * lit), Math.min(1, gCol * lit), Math.min(1, bCol * lit), 1).uv2(light).endVertex(); } }
        }
    }
}
