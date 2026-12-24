package cn.saodg.client.combat;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Something torn out of the struck floor, lit by the blast and cooling as it falls. Vanilla block particles are darkened, so on a bright zone they read as soot. */
abstract class BlastChip extends TerrainParticle {
    private static final float VANILLA_SHADE = .6F, COOL_TICKS = 12;
    private final float red, green, blue;

    BlastChip(ClientLevel level, Vec3 at, Vec3 velocity, BlockState state, BlockPos floor) {
        super(level, at.x, at.y, at.z, 0, 0, 0, state, floor);
        // The vanilla constructor rewrites any speed it is given into a small random one.
        setParticleSpeed(velocity.x, velocity.y, velocity.z);
        updateSprite(state, floor); red = rCol / VANILLA_SHADE; green = gCol / VANILLA_SHADE; blue = bCol / VANILLA_SHADE; shade();
    }
    private float heat() { return Math.max(0, 1 - age / COOL_TICKS); }
    private void shade() { float heat = heat(); setColor(red * (.85F + .15F * heat), green * (.85F + .07F * heat), blue * (.85F - .07F * heat)); }
    @Override public void tick() { super.tick(); shade(); }
    @Override public int getLightColor(float partial) { return lit(super.getLightColor(partial), age); }
    /** World light, or the flash of the blow for as long as that is brighter. It fades fast: lamplight turns grey stone to sand. */
    static int lit(int light, int age) { float heat = Math.max(0, 1 - age / COOL_TICKS); return LightTexture.pack(Math.max(LightTexture.block(light), Math.round(14 * heat * heat * heat)), LightTexture.sky(light)); }
}
