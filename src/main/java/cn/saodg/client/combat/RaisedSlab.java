package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** A slab of floor pushed up at the edge of a crater, leaning outwards. Up in two ticks, stands a while, then sinks back. */
final class RaisedSlab extends BlastChunk {
    private static final float RISE_TICKS = 2.4F, SINK_TICKS = 11;
    private final float height, lean;
    private final Quaternionf facing;

    RaisedSlab(ClientLevel level, Vec3 at, Vec3 out, BlockState state, BlockPos floor, float size) {
        super(level, at, Vec3.ZERO, state, floor, size); shape(size * .62F, size * .85F, size * (.20F + .10F * random.nextFloat())); height = size * .85F;
        hasPhysics = false; gravity = 0; lifetime = 26 + random.nextInt(16); lean = .45F + random.nextFloat() * .55F;
        facing = new Quaternionf().rotationY((float) Math.atan2(out.x, out.z) + (random.nextFloat() - .5F) * .9F).rotateZ((random.nextFloat() - .5F) * .7F);
    }
    @Override public void render(VertexConsumer out, Camera camera, float partial) {
        float time = age + partial, up = Mth.clamp(time / RISE_TICKS, 0, 1), down = Mth.clamp((time - lifetime + SINK_TICKS) / SINK_TICKS, 0, 1); up = 1 - (1 - up) * (1 - up);
        // Overshoots, drops back a little and settles: it has weight.
        float knock = time < RISE_TICKS ? 0 : .10F * (float) (Math.exp(-(time - RISE_TICKS) * .45F) * Math.cos((time - RISE_TICKS) * .9F)), stood = up + knock - down * down * 1.25F;
        solid(out, camera, partial, new Quaternionf(facing).rotateX(lean * (.35F + .65F * up)), 1, height * (stood * 1.15F - .95F));
    }
}
