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
    private final Vector3f[] corners = new Vector3f[8];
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
    /** A block with every corner pushed in by a different amount, some of them almost to a point. */
    final void shape(float x, float y, float z) {
        for (int i = 0; i < 8; i++) { corners[i] = new Vector3f((i & 1) == 0 ? -x : x, (i & 2) == 0 ? -y : y, (i & 4) == 0 ? -z : z).mul(.42F + .58F * random.nextFloat(), .5F + .5F * random.nextFloat(), .42F + .58F * random.nextFloat()); }
    }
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
        var at = new Vector3f[8]; for (int i = 0; i < 8; i++) { at[i] = new Vector3f(corners[i]).mul(size).rotate(spin); }
        for (var face : FACES) {
            var normal = new Vector3f(at[face[2]]).sub(at[face[0]]).cross(new Vector3f(at[face[3]]).sub(at[face[1]])); if (normal.lengthSquared() < 1.0E-10F) { continue; } normal.normalize();
            // Far more contrast than block shading: a dark side, a lit side and warm light from the blow while it lasts.
            float lit = .30F + .74F * Math.max(0, normal.dot(SUN)) + .14F * Math.max(0, -normal.y) * Math.max(0, 1 - age / 10F);
            for (int i = 0; i < 4; i++) { var corner = at[face[i]]; out.vertex(x + corner.x, y + corner.y, z + corner.z).uv(i == 1 || i == 2 ? getU1() : getU0(), i >= 2 ? getV0() : getV1()).color(Math.min(1, rCol * lit), Math.min(1, gCol * lit), Math.min(1, bCol * lit), 1).uv2(light).endVertex(); }
        }
    }
}
