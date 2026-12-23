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

/** A solid lump of the struck floor: a textured cube that tumbles through the air and settles. */
final class BlastChunk extends BlastChip {
    private static final int SINK_TICKS = 8;
    /** Normal, then the two directions along the face, so that right x up points outwards. */
    private static final Vector3f[][] FACES = {
            face(0, 1, 0, 1, 0, 0, 0, 0, -1), face(0, -1, 0, 1, 0, 0, 0, 0, 1), face(0, 0, 1, 1, 0, 0, 0, 1, 0),
            face(0, 0, -1, -1, 0, 0, 0, 1, 0), face(1, 0, 0, 0, 0, -1, 0, 1, 0), face(-1, 0, 0, 0, 0, 1, 0, 1, 0)};
    private final float half, spinX, spinY, spinZ;
    private float turned, before;

    BlastChunk(ClientLevel level, Vec3 at, Vec3 velocity, BlockState state, BlockPos floor, float size) {
        super(level, at, velocity, state, floor); half = size / 2; setSize(size * .8F, size * .8F); setPos(at.x, at.y, at.z);
        lifetime = 26 + random.nextInt(12); friction = .98F;
        spinX = (random.nextFloat() - .5F) * .55F; spinY = (random.nextFloat() - .5F) * .35F; spinZ = (random.nextFloat() - .5F) * .55F; turned = before = random.nextFloat() * 40;
    }
    private static Vector3f[] face(float nx, float ny, float nz, float rx, float ry, float rz, float ux, float uy, float uz) { return new Vector3f[] {new Vector3f(nx, ny, nz), new Vector3f(rx, ry, rz), new Vector3f(ux, uy, uz)}; }
    @Override public void tick() { super.tick(); before = turned; if (!onGround) { turned++; } }
    @Override public void render(VertexConsumer out, Camera camera, float partial) {
        var eye = camera.getPosition(); float x = (float) (Mth.lerp(partial, xo, this.x) - eye.x), y = (float) (Mth.lerp(partial, yo, this.y) - eye.y) + bbHeight / 2, z = (float) (Mth.lerp(partial, zo, this.z) - eye.z);
        float left = Math.min(1, (lifetime - age - partial) / SINK_TICKS), size = half * Math.max(0, left), turn = Mth.lerp(partial, before, turned); int light = getLightColor(partial);
        var spin = new Quaternionf().rotationXYZ(turn * spinX, turn * spinY, turn * spinZ); var normal = new Vector3f(); var corner = new Vector3f();
        for (var face : FACES) {
            normal.set(face[0]).rotate(spin); float shade = .62F + .30F * normal.y + .08F * Math.abs(normal.x);
            for (int i = 0; i < 4; i++) {
                int right = i == 1 || i == 2 ? 1 : -1, up = i >= 2 ? 1 : -1;
                corner.set(face[0]).add(face[1].x * right + face[2].x * up, face[1].y * right + face[2].y * up, face[1].z * right + face[2].z * up).mul(size).rotate(spin);
                out.vertex(x + corner.x, y + corner.y, z + corner.z).uv(right > 0 ? getU1() : getU0(), up > 0 ? getV0() : getV1()).color(rCol * shade, gCol * shade, bCol * shade, 1).uv2(light).endVertex();
            }
        }
    }
}
