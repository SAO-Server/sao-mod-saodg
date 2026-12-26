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

/** A slab of floor torn up at the edge of a crater. Up in two ticks, then its own weight tips it outwards and slams it flat about six ticks after the blow. */
final class RaisedSlab extends BlastChunk {
    private static final float RISE_TICKS = 2, TIP = 2.6F, SINK_TICKS = 9, FLAT = Mth.HALF_PI - .05F;
    private final float height, thick, lean, turn, roll, down;
    private boolean fallen;

    RaisedSlab(ClientLevel level, CombatCue cue, Vec3 at, Vec3 out, BlockState state, BlockPos floor, float size) {
        super(level, cue, at, Vec3.ZERO, state, floor, size); height = size * .85F; thick = size * (.20F + .10F * random.nextFloat()); shape(size * .62F, height, thick);
        hasPhysics = false; gravity = 0; lifetime = 24 + random.nextInt(10); lean = .30F + random.nextFloat() * .35F; down = 5.4F + random.nextFloat() * 1.4F;
        turn = (float) Math.atan2(out.x, out.z) + (random.nextFloat() - .5F) * .9F; roll = (random.nextFloat() - .5F) * .7F;
    }
    @Override public void tick() {
        super.tick(); if (!fallen && age >= down) { fallen = true; settle(new Vec3(x + Mth.sin(turn) * height * .8F, y, z + Mth.cos(turn) * height * .8F)); }
    }
    @Override public void render(VertexConsumer out, Camera camera, float partial) {
        float time = age + partial, up = Mth.clamp(time / RISE_TICKS, 0, 1), sunk = Mth.clamp((time - lifetime + SINK_TICKS) / SINK_TICKS, 0, 1), fall = Mth.clamp((time - TIP) / (down - TIP), 0, 1); up = 1 - (1 - up) * (1 - up);
        // Overshoots as it breaks loose, hangs for a moment, then falls faster and faster and jumps once where it hits.
        float knock = time < RISE_TICKS ? 0 : .10F * (float) (Math.exp(-(time - RISE_TICKS) * .45F) * Math.cos((time - RISE_TICKS) * .9F)), bounce = time < down ? 0 : .16F * (float) Math.exp(-(time - down) * .9F) * Math.abs(Mth.sin((time - down) * 1.5F)); fall *= fall;
        var way = new Quaternionf().rotationY(turn).rotateZ(roll * (1 - fall)).rotateX(Mth.lerp(fall, lean * (.35F + .65F * up), FLAT) - bounce);
        var middle = new Vector3f(0, height * Mth.lerp(fall, (up + knock) * 1.15F - .95F, .72F), 0); if (fall > 0) { middle.lerp(new Vector3f(middle).rotate(way), fall); }
        solid(out, camera, partial, way, 1, middle.add(0, thick * .45F * fall - (thick * 2.2F + height * .9F * (1 - fall)) * sunk * sunk, 0));
    }
}
