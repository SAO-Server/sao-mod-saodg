package cn.saodg.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * When world effects are drawn. They write no depth, so clouds, rain and the transparency pass would paint over anything
 * drawn right after the particles; this waits until the whole level is finished. {@code AFTER_LEVEL} no longer carries the
 * camera's rotation, which is why the matrix of the same frame's {@code AFTER_PARTICLES} is kept.
 */
public final class WorldStage {
    private static final Matrix4f CAMERA = new Matrix4f();
    private static boolean ready, depth;

    /** Camera-relative matrix when it is time to draw, otherwise null. */
    public static Matrix4f begin(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) { CAMERA.set(event.getPoseStack().last().pose()); ready = true; depth = false; }
        if (!ready || event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) { return null; }
        if (!depth) { depth = true; restoreDepth(event); }
        return CAMERA;
    }
    /**
     * Fabulous graphics joins its layers with a full-screen quad that also overwrites the world's depth, which would hide every
     * depth-tested effect. The particle layer still holds a copy. The hand is drawn next and clears depth, so nothing else sees this.
     */
    private static void restoreDepth(RenderLevelStageEvent event) {
        var particles = event.getLevelRenderer().getParticlesTarget(); if (particles == null) { return; }
        var main = Minecraft.getInstance().getMainRenderTarget(); main.copyDepthFrom(particles); main.bindWrite(false);
    }
    private WorldStage() {}
}
