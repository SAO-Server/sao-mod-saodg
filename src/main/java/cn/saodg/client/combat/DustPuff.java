package cn.saodg.client.combat;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Dust knocked out of the floor and tinted like it, as bright as the place it is in. Rises fast, swells, then hangs and thins within a second. */
final class DustPuff extends TextureSheetParticle {
    private final float size, peak;

    DustPuff(ClientLevel level, Vec3 at, Vec3 velocity, int stone, float size, float peak, int ticks) {
        super(level, at.x, at.y, at.z);
        setParticleSpeed(velocity.x, velocity.y, velocity.z); this.size = size; this.peak = peak; lifetime = ticks; friction = .86F; gravity = 0; hasPhysics = false;
        float shade = .86F + random.nextFloat() * .14F;
        // Halfway to a warm grey: a pure map colour looks like paint, plain white looks like steam.
        setColor(shade * (.62F + .38F * (stone >> 16 & 255) / 255F), shade * (.59F + .38F * (stone >> 8 & 255) / 255F), shade * (.54F + .38F * (stone & 255) / 255F));
        // The first and last frames of the vanilla smoke are thin wisps; the ones between are full clouds.
        roll = oRoll = random.nextFloat() * Mth.TWO_PI; alpha = 0;
        setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES)).getSprite(new ResourceLocation("big_smoke_" + (1 + random.nextInt(8)))));
    }
    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }
    @Override public void tick() { super.tick(); oRoll = roll; roll += .01F; }
    @Override public float getQuadSize(float partial) { float left = 1 - Math.min(1, (age + partial) / lifetime); return size * (1 - .65F * left * left * left); }
    @Override public void render(com.mojang.blaze3d.vertex.VertexConsumer out, Camera camera, float partial) {
        float t = Math.min(1, (age + partial) / lifetime); alpha = peak * Math.min(1, t * 9) * (1 - t) * (1 - t * .3F) * SightLines.left(new Vec3(Mth.lerp(partial, xo, x), Mth.lerp(partial, yo, y), Mth.lerp(partial, zo, z)).subtract(camera.getPosition()), SightLines.bodies());
        super.render(out, camera, partial);
    }
}
