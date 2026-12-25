package cn.saodg.client.combat;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Something torn out of the struck floor, lit by the blast and cooling as it falls. Vanilla block particles are darkened, so on a bright zone they read as soot. */
abstract class BlastChip extends TerrainParticle {
    /** The glare of the blow is on it for two ticks. Any longer and grey stone looks like sand or cardboard. */
    private static final float VANILLA_SHADE = .6F, COOL_TICKS = 2.5F;
    /** How many pieces may lie around at once, by quality level. */
    private static final int[] MOST = {60, 300, 900};
    private static final List<BlastChip> ALIVE = new ArrayList<>();
    private final float red, green, blue;
    /** Without block collision a piece stops at the height it was torn from, which is all the light version needs. */
    private final double rest;

    BlastChip(ClientLevel level, Vec3 at, Vec3 velocity, BlockState state, BlockPos floor) {
        super(level, at.x, at.y, at.z, 0, 0, 0, state, floor);
        // The vanilla constructor rewrites any speed it is given into a small random one.
        setParticleSpeed(velocity.x, velocity.y, velocity.z);
        hasPhysics = FxSettings.quality() > FxSettings.LIGHT; rest = at.y - .04; ALIVE.add(this);
        updateSprite(state, floor); red = rCol / VANILLA_SHADE; green = gCol / VANILLA_SHADE; blue = bCol / VANILLA_SHADE; shade();
    }
    static boolean full() { return ALIVE.size() >= MOST[FxSettings.quality()]; }
    static void tidy() { ALIVE.removeIf(piece -> !piece.isAlive()); }
    static void clear() { ALIVE.clear(); }
    @Override public void move(double x, double y, double z) {
        super.move(x, y, z); if (!hasPhysics && gravity > 0 && this.y < rest) { setPos(this.x, rest, this.z); yd = 0; onGround = true; }
    }
    private float heat() { return Math.max(0, 1 - age / COOL_TICKS); }
    private void shade() { float heat = heat(); setColor(red * (.85F + .15F * heat), green * (.85F + .07F * heat), blue * (.85F - .07F * heat)); }
    @Override public void tick() { super.tick(); shade(); }
    @Override public int getLightColor(float partial) { return lit(super.getLightColor(partial), age); }
    /** World light, or the flash of the blow for as long as that is brighter. */
    static int lit(int light, int age) { float heat = Math.max(0, 1 - age / COOL_TICKS); return LightTexture.pack(Math.max(LightTexture.block(light), Math.round(14 * heat * heat * heat)), LightTexture.sky(light)); }
}
