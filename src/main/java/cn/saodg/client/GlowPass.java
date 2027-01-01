package cn.saodg.client;

import cn.saodg.client.combat.CombatEffectsRenderer;
import cn.saodg.client.combat.FxSettings;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.shaders.BlendMode;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Makes the fight's light behave like light. Between the first and the last listener of {@code AFTER_LEVEL}, effects are
 * drawn into a floating point buffer that shares the world's depth, so overlapping light can add up past white. The result
 * is laid over the picture with a halo, lights the floor and mobs around it and lets the air shiver under a heavy blow.
 *
 * <p>Attack warnings are not part of this: they are drawn afterwards, straight onto the finished picture, so no glow can
 * wash them out. A frame without effects costs nothing. Where this cannot run, everything is drawn directly as before.
 *
 * <p>When the sword skill mod is installed its pass is used instead, see {@link CoreGlow}: one composite per frame for all.
 */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class GlowPass {
    static final int LIGHTS = 8, WARPS = 4;
    private static final int LEVELS = 5, IDLE_FRAMES = 600;
    private static final Matrix4f VIEW = new Matrix4f();
    private static final BlendMode USUAL = new BlendMode(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL14.GL_FUNC_ADD);
    private static final List<Lamp> LAMPS = new ArrayList<>();
    private static final List<Vector4f> RINGS = new ArrayList<>();
    private static final Buffer[] SMALLER = new Buffer[LEVELS], WIDER = new Buffer[LEVELS];
    private static ShaderInstance shader;
    private static Buffer light;
    /** The world as it was before the effects, colour and depth. */
    private static TextureTarget world;
    /** Allowed this frame; really collecting, decided when the first effect asks; something was drawn. */
    private static boolean failed, ready, open, used;
    /** Everything of this frame goes into the pass of another mod. */
    private static boolean shared;
    private static int idle;
    /** How many sizes the halo uses now, and whether it starts at a quarter of the picture instead of half. */
    private static int levels = LEVELS;
    private static boolean coarse;

    /** One source of light in view space. */
    static final class Lamp {
        final Vector3f at, color; float reach, power;
        Lamp(Vector3f at, Vector3f color, float reach, float power) { this.at = at; this.color = color; this.reach = reach; this.power = power; }
    }

    public static void shader(ShaderInstance loaded) { shader = loaded; failed = false; release(); }

    /** Needs its own shader and the detailed surfaces, which a shader pack cannot draw; the lowest effect quality leaves it out. */
    static boolean usable(boolean loaded, boolean broken, boolean detailed, int quality) { return loaded && !broken && detailed && quality > 0; }
    /** Strength of the halo. Without flashes half of it stays, so light still looks like light. */
    static float bloom(float flash) { return .45F * (.5F + .5F * flash); }
    /** Bent air is motion on the screen: whoever turned off flashes or shaking does not want it. */
    static float bend(float flash, float shake) { return flash <= 0 ? 0 : flash * Math.min(1, shake); }

    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void begin(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) { return; }
        ready = open = used = shared = false; LAMPS.clear(); RINGS.clear(); LightBrush.frame();
        var matrix = WorldStage.begin(event); if (matrix == null) { return; }
        // Whose pass it will be is decided at the first effect: the other one opens at this same moment, in no fixed order.
        if (!usable(true, false, !CombatEffectsRenderer.plain(), FxSettings.quality())) { release(); return; }
        ready = true; VIEW.set(matrix);
    }
    /** Whether this frame is being collected: glowing things go here, warnings wait for the finished picture. */
    public static boolean collecting() {
        if (ready) {
            // Portal and minimap mods draw the world a second time into buffers of their own; there the effects are drawn directly.
            ready = false; shared = CoreGlow.installed().active(); if (shared) { release(); return open = true; } var main = Minecraft.getInstance().getMainRenderTarget();
            open = usable(shader != null, failed, true, FxSettings.quality()) && main.useDepth && main.width > 0 && main.height > 0 && GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) == main.frameBufferId;
        }
        return open;
    }

    /** Draws into the light buffer while it is open, otherwise straight onto the picture. */
    public static void paint(Runnable shapes) {
        if (!collecting()) { shapes.run(); return; }
        if (shared) { share(CoreGlow.installed(), shapes); return; }
        var main = Minecraft.getInstance().getMainRenderTarget();
        try { if (!used) { prepare(main); } GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, light.frame); }
        catch (RuntimeException error) { fail(error); main.bindWrite(false); }
        try { shapes.run(); } finally { main.bindWrite(false); }
    }

    private static void share(CoreGlow pass, Runnable shapes) {
        pass.bind(); int depth = pass.depth(); LightBrush.depth(depth, depth == 0 ? 0 : Minecraft.getInstance().gameRenderer.getDepthFar());
        try { shapes.run(); } finally { pass.unbind(); }
    }
    /** The view with its origin moved to a place relative to the camera. */
    private static PoseStack at(Vec3 place) { var pose = new PoseStack(); pose.mulPoseMatrix(VIEW); pose.translate(place.x, place.y, place.z); return pose; }

    /** A source at a place relative to the camera that lights everything within {@code reach} blocks. */
    public static void light(Vec3 at, double reach, Vector3f color, double power) {
        if (!open || power <= .03 || reach <= .2 || at.lengthSqr() > 64 * 64) { return; }
        if (shared) { CoreGlow.installed().light(at(at), color(color), (float) power, (float) reach); return; }
        add(LAMPS, new Lamp(VIEW.transformPosition(at.toVector3f()), new Vector3f(color), (float) reach, (float) power));
    }
    static int color(Vector3f color) { return channel(color.x) << 16 | channel(color.y) << 8 | channel(color.z); }
    private static int channel(float value) { return Math.round(Math.max(0, Math.min(1, value)) * 255); }
    /** Sources close together count as one, or every spark of a burst would take a place of its own. */
    static void add(List<Lamp> lamps, Lamp more) {
        for (var lamp : lamps) {
            if (lamp.at.distance(more.at) > Math.max(lamp.reach, more.reach) * .45F) { continue; }
            float share = more.power / (more.power + lamp.power); lamp.at.lerp(more.at, share); lamp.color.lerp(more.color, share);
            lamp.reach = Math.max(lamp.reach, more.reach); lamp.power = Math.max(lamp.power, more.power) + .18F * Math.min(lamp.power, more.power); return;
        }
        lamps.add(more);
    }
    /** A ring of bent air around a place relative to the camera. Strength is in thousandths of the screen's height. */
    public static void warp(Vec3 at, double radius, double strength) {
        double allowed = strength * bend(FxSettings.flash(), FxSettings.shake()); if (!open || RINGS.size() >= WARPS || allowed <= .05) { return; }
        if (shared) { CoreGlow.installed().warp(at(at), (float) radius, (float) allowed); return; }
        var projection = RenderSystem.getProjectionMatrix(); var on = projection.transform(new Vector4f(VIEW.transformPosition(at.toVector3f()), 1)); if (on.w < .6F) { return; }
        RINGS.add(new Vector4f(on.x / on.w * .5F + .5F, on.y / on.w * .5F + .5F, (float) (radius * projection.m11() / on.w * .5), (float) (allowed * .001)));
    }

    @SubscribeEvent(priority = EventPriority.LOW) public static void finish(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) { return; }
        if (shared) { ready = open = shared = false; LightBrush.depth(0, 0); return; }
        boolean drawn = open && used; ready = open = false; if (!drawn) { if (light != null && ++idle > IDLE_FRAMES) { release(); } return; } idle = 0;
        var main = Minecraft.getInstance().getMainRenderTarget(); var previous = RenderSystem.getShader();
        boolean test = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), blend = GL11.glIsEnabled(GL11.GL_BLEND), cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), mask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        try {
            RenderSystem.disableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableBlend(); RenderSystem.disableCull(); RenderSystem.setShader(() -> shader);
            LightBrush.depth(0, 0); copy(main, GL11.GL_COLOR_BUFFER_BIT); shader.setSampler("Scene", world.getColorTextureId()); shader.setSampler("Depth", world.getDepthTextureId());
            var from = light;
            for (int i = 0; i < levels; i++) { into(SMALLER[i], i == 0 ? 0 : 1, from, from); from = SMALLER[i]; }
            for (int i = levels - 2; i >= 0; i--) { into(WIDER[i], 2, from, SMALLER[i]); from = WIDER[i]; }
            main.bindWrite(true); uniforms(main); quad(3, light, from);
        } catch (RuntimeException error) { fail(error); }
        finally {
            // Shaders set their own blending only when it differs from the last one's, so leave the usual one behind for whoever draws next.
            USUAL.apply(); RenderSystem.defaultBlendFunc();
            main.bindWrite(true); RenderSystem.depthMask(mask); RenderSystem.setShader(() -> previous);
            if (test) { RenderSystem.enableDepthTest(); } else { RenderSystem.disableDepthTest(); }
            if (blend) { RenderSystem.enableBlend(); } else { RenderSystem.disableBlend(); }
            if (cull) { RenderSystem.enableCull(); } else { RenderSystem.disableCull(); }
        }
    }
    private static void uniforms(RenderTarget main) {
        float flash = FxSettings.flash(); shader.safeGetUniform("Unproject").set(RenderSystem.getProjectionMatrix().invert(new Matrix4f()));
        shader.safeGetUniform("Aspect").set(main.width / (float) main.height); shader.safeGetUniform("Bloom").set(bloom(flash));
        LAMPS.sort((a, b) -> Float.compare(b.power * b.reach, a.power * a.reach)); int lamps = Math.min(LIGHTS, LAMPS.size());
        Matrix4f[] places = {new Matrix4f().zero(), new Matrix4f().zero()}, colors = {new Matrix4f().zero(), new Matrix4f().zero()};
        for (int i = 0; i < lamps; i++) {
            var lamp = LAMPS.get(i); places[i / 4].setColumn(i % 4, new Vector4f(lamp.at, lamp.reach)); colors[i / 4].setColumn(i % 4, new Vector4f(lamp.color, Math.min(2.6F, lamp.power) * (.35F + .65F * flash)));
        }
        shader.safeGetUniform("LightCount").set(lamps); shader.safeGetUniform("PlacesA").set(places[0]); shader.safeGetUniform("PlacesB").set(places[1]); shader.safeGetUniform("ColorsA").set(colors[0]); shader.safeGetUniform("ColorsB").set(colors[1]);
        var rings = new Matrix4f().zero(); for (int i = 0; i < RINGS.size(); i++) { rings.setColumn(i, RINGS.get(i)); }
        shader.safeGetUniform("WarpCount").set(RINGS.size()); shader.safeGetUniform("Warps").set(rings);
    }

    private static void prepare(RenderTarget main) {
        boolean low = FxSettings.quality() < FxSettings.MAXIMUM;
        boolean fresh = light == null || low != coarse || light.width != main.width || light.height != main.height || world.isStencilEnabled() != main.isStencilEnabled();
        if (fresh) { release(); light = new Buffer(main.width, main.height); }
        // Attached anew every time: a change of the interface scale replaces the main picture's depth by one of the same size and number.
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, light.frame);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, main.isStencilEnabled() ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, main.getDepthTextureId(), 0);
        if (fresh) {
            light.check();
            // Without its largest size the halo costs a quarter and still reaches as far.
            coarse = low; levels = low ? LEVELS - 1 : LEVELS; int width = main.width, height = main.height; if (low) { width /= 2; height /= 2; }
            for (int i = 0; i < levels; i++) {
                width = Math.max(1, width / 2); height = Math.max(1, height / 2); SMALLER[i] = new Buffer(width, height); SMALLER[i].check();
                if (i < levels - 1) { WIDER[i] = new Buffer(width, height); WIDER[i].check(); }
            }
            world = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX); if (main.isStencilEnabled()) { world.enableStencil(); }
            world.setFilterMode(GL11.GL_LINEAR); // Bent air stretches the picture; nearest pixels would show as steps.
        }
        copy(main, GL11.GL_DEPTH_BUFFER_BIT); LightBrush.depth(world.getDepthTextureId(), Minecraft.getInstance().gameRenderer.getDepthFar());
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, light.frame); GL30.glClearBufferfv(GL11.GL_COLOR, 0, new float[] {0, 0, 0, 0}); used = true;
    }
    private static void copy(RenderTarget main, int what) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId); GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, world.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, main.width, main.height, 0, 0, main.width, main.height, what, GL11.GL_NEAREST); GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
    }
    private static void into(Buffer target, int pass, Buffer source, Buffer base) {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.frame); GlStateManager._viewport(0, 0, target.width, target.height); quad(pass, source, base);
    }
    private static void quad(int pass, Buffer source, Buffer base) {
        shader.setSampler("Source", source.texture); shader.setSampler("Base", base.texture); shader.safeGetUniform("Pass").set(pass); shader.safeGetUniform("Texel").set(1F / source.width, 1F / source.height);
        var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        buffer.vertex(-1, -1, 0).endVertex(); buffer.vertex(1, -1, 0).endVertex(); buffer.vertex(1, 1, 0).endVertex(); buffer.vertex(-1, 1, 0).endVertex(); BufferUploader.drawWithShader(buffer.end());
    }

    /** A driver that cannot do this keeps the direct look until resources are loaded again. */
    private static void fail(RuntimeException error) {
        failed = true; ready = open = false; com.mojang.logging.LogUtils.getLogger().warn("Combat glow is off, effects are drawn directly", error); release();
    }
    /** The shared picture is only needed in a world: a client level that goes away takes the buffers with it. */
    @SubscribeEvent public static void unload(LevelEvent.Unload event) { if (event.getLevel().isClientSide()) { ready = open = false; release(); } }
    /**
     * Gives all pictures back. The game leaves no picture bound at all after freeing one, and this happens in the middle of a frame:
     * whatever comes next, the held weapon first of all, would be drawn past the world and be missing for that frame.
     */
    private static void release() {
        LightBrush.depth(0, 0); idle = 0; if (light == null && world == null) { return; } int bound = GlStateManager.getBoundFramebuffer();
        if (freed(bound)) { bound = Minecraft.getInstance().getMainRenderTarget().frameBufferId; }
        if (light != null) { light.free(); } light = null;
        for (int i = 0; i < LEVELS; i++) { if (SMALLER[i] != null) { SMALLER[i].free(); } if (WIDER[i] != null) { WIDER[i].free(); } SMALLER[i] = WIDER[i] = null; }
        if (world != null) { world.destroyBuffers(); } world = null; GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, bound);
    }
    /** Whether this is one of the pictures that are about to go. */
    private static boolean freed(int frame) {
        if (light != null && light.frame == frame || world != null && world.frameBufferId == frame) { return true; }
        for (int i = 0; i < LEVELS; i++) { if (SMALLER[i] != null && SMALLER[i].frame == frame || WIDER[i] != null && WIDER[i].frame == frame) { return true; } } return false;
    }

    /** How many pixels the offscreen pictures hold right now, 0 when there are none. */
    static long pixels() {
        long sum = light == null ? 0 : (long) light.width * light.height + (long) world.width * world.height;
        for (int i = 0; i < LEVELS; i++) { for (var picture : new Buffer[] {SMALLER[i], WIDER[i]}) { if (picture != null) { sum += (long) picture.width * picture.height; } } } return sum;
    }
    /** One picture with 16 bit floating point colour. */
    private static final class Buffer {
        final int frame, texture, width, height;
        Buffer(int width, int height) {
            this.width = width; this.height = height; texture = TextureUtil.generateTextureId(); GlStateManager._bindTexture(texture);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR); GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE); GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, width, height, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (IntBuffer) null); GlStateManager._bindTexture(0);
            frame = GlStateManager.glGenFramebuffers(); GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame); GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        }
        void check() {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame); int status = GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) { throw new IllegalStateException("Framebuffer status " + status); }
        }
        void free() { TextureUtil.releaseTextureId(texture); GlStateManager._glDeleteFramebuffers(frame); }
    }
    private GlowPass() {}
}
