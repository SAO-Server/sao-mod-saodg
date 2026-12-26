package cn.saodg.client;

import cn.saodg.client.combat.FxSettings;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Draws light, shards and dust that stand in the world. Shapes come from here, their surface from combat_light.fsh, which
 * tears and streaks them. Where that shader cannot be used (a shader pack is on, or it failed to load) the same shapes are
 * drawn with the vanilla colour shader, soft at the edges and unevenly bright. Coordinates are relative to the camera.
 */
public final class LightBrush {
    /** Surfaces of combat_light.fsh. The comment says what the two texture coordinates mean. */
    public static final int
            BLADE = 1,  // tail 0 to tip 1; cutting edge 0 to inside 1
            STREAK = 2, // blocks along the line; across it, -1 to 1
            RING = 3,   // blocks along the arc; across it, -1 to 1
            POOL = 4,   // unit disc on the floor
            BEAM = 5,   // across, -1 to 1; height in blocks
            FLAME = 6,  // blocks along the base; root 0 to tip 1
            RAYS = 7,   // unit disc facing the camera
            FACET = 8,  // two corner weights of a triangle
            ORB = 9,    // unit disc facing the camera
            DUST = 10,  // unit disc facing the camera, ordinary cover instead of light
            AURA = 11,  // across, -1 to 1; feet 0 to tips 1
            VOID = 12,  // place in a portal, -1 to 1 along its longer side, moved with the view as if it lay far behind
            SWIRL = 13, // the same, less far behind
            SPIKE = 14; // root 0 to point 1; across, -1 to 1
    private static final Vector3f WHITE = new Vector3f(1, 1, 1);
    /** Quads the light version may spend on decoration in one frame. Warnings are drawn whatever it says. */
    static final int LIGHT_QUADS = 900;
    private static ShaderInstance shader;
    private static boolean soft;
    /** Corners drawn this frame. */
    private static int corners;
    private final BufferBuilder out;
    private final Matrix4f matrix;
    private final boolean rich;
    private int material, seed;
    /** Corners of solid shapes in the plain drawing, seven numbers each. They cover what is behind them, so they wait for a batch of their own. */
    private float[] solid = new float[0];
    private int filled;

    private LightBrush(BufferBuilder out, Matrix4f matrix, boolean rich) { this.out = out; this.matrix = matrix; this.rich = rich; }
    public static void shader(ShaderInstance loaded) { shader = loaded; }
    /** Whether surfaces have their full detail. Callers use it to add simple shapes the detailed surface already contains. */
    public static boolean detailed() { return shader != null && !ShaderPacks.active(); }

    /** The world's depth while {@link GlowPass} collects, so dust and fire end softly where they meet it. 0 for the direct look. */
    static void depth(int texture, float far) { soft = far > 0; if (shader != null) { shader.setSampler("SceneDepth", texture); shader.safeGetUniform("Far").set(far); } }

    /** Someone alive whom clouds and fire must not hide: middle relative to the camera, half width, half height. */
    public record Body(Vec3 middle, double wide, double tall) {}
    public static final int BODIES = 8;
    /** Clouds and flames drawn from now on thin out in front of these, see "sight" in combat_light.fsh. */
    public static void spare(Matrix4f matrix, List<Body> bodies) {
        if (shader == null) { return; } int count = Math.min(BODIES, bodies.size()); Matrix4f[] places = {new Matrix4f().zero(), new Matrix4f().zero()}; float[] tall = new float[BODIES];
        for (int i = 0; i < count; i++) { var body = bodies.get(i); places[i / 4].setColumn(i % 4, new Vector4f(matrix.transformPosition(body.middle().toVector3f()), (float) body.wide())); tall[i] = (float) body.tall(); }
        var up = matrix.transformDirection(new Vector3f(0, 1, 0)); shader.safeGetUniform("BodyCount").set(count); shader.safeGetUniform("BodiesA").set(places[0]); shader.safeGetUniform("BodiesB").set(places[1]);
        shader.safeGetUniform("TallA").set(tall[0], tall[1], tall[2], tall[3]); shader.safeGetUniform("TallB").set(tall[4], tall[5], tall[6], tall[7]); shader.safeGetUniform("Up").set(up.x, up.y, up.z);
    }

    static void frame() { corners = 0; }
    /** Quads drawn this frame, including those of other batches that were {@link #count}ed. */
    public static int quads() { return corners / 4; }
    public static void count(int quads) { corners += quads * 4; }
    /** Whether another decorative piece may be drawn in this frame. */
    public boolean room() { return room(FxSettings.quality(), quads()); }
    static boolean room(int quality, int quads) { return quality != FxSettings.LIGHT || quads < LIGHT_QUADS; }

    /** One batch that blocks can hide but that never hides anything itself. It becomes part of the glow while that is open. */
    public static void draw(Matrix4f matrix, Consumer<LightBrush> shapes) { GlowPass.paint(() -> direct(matrix, shapes)); }
    private static void direct(Matrix4f matrix, Consumer<LightBrush> shapes) {
        boolean rich = detailed();
        RenderSystem.enableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
        if (rich) { RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA); RenderSystem.setShader(() -> shader); }
        else { RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE); RenderSystem.setShader(GameRenderer::getPositionColorShader); }
        try {
            var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, rich ? DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP : DefaultVertexFormat.POSITION_COLOR);
            var brush = new LightBrush(buffer, matrix, rich); shapes.accept(brush); BufferUploader.drawWithShader(buffer.end()); brush.solids(buffer);
        } finally {
            RenderSystem.defaultBlendFunc(); RenderSystem.disableBlend(); RenderSystem.enableCull(); RenderSystem.depthMask(true);
        }
    }
    /** Plain light can only make a picture brighter, on snow or against the sky nothing would be left of a hard shape. */
    private void solids(BufferBuilder out) {
        if (filled == 0) { return; } RenderSystem.defaultBlendFunc(); out.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < filled; i += 7) { out.vertex(matrix, solid[i], solid[i + 1], solid[i + 2]).color(solid[i + 3], solid[i + 4], solid[i + 5], solid[i + 6]).endVertex(); } BufferUploader.drawWithShader(out.end());
    }
    /** Chooses the surface of what is drawn next. Shapes with different seeds never repeat each other. */
    public LightBrush with(int material, int seed) { this.material = material; this.seed = seed & 255; return this; }
    /** Strength at the border of a shape: the detailed surface ends it itself, plain colours have to fade there. */
    private float border(float alpha) { return rich ? alpha : 0; }

    public void vertex(Vec3 at, Vector3f color, float alpha, double u, double v) { vertex(at.x, at.y, at.z, color, alpha, u, v); }
    public void vertex(double x, double y, double z, Vector3f color, float alpha, double u, double v) {
        corners++;
        if (rich) {
            out.vertex(matrix, (float) x, (float) y, (float) z).color(Mth.clamp(color.x, 0, 1), Mth.clamp(color.y, 0, 1), Mth.clamp(color.z, 0, 1), Mth.clamp(alpha, 0, 1)).uv((float) u, (float) v).uv2(material, seed).endVertex();
        } else if (material == SPIKE) {
            if (filled == solid.length) { solid = java.util.Arrays.copyOf(solid, Math.max(448, solid.length * 2)); }
            for (double value : new double[] {x, y, z, Mth.clamp(color.x, 0, 1), Mth.clamp(color.y, 0, 1), Mth.clamp(color.z, 0, 1), Mth.clamp(alpha, 0, 1)}) { solid[filled++] = (float) value; }
        } else {
            float rough = material == FACET || material == ORB ? 1 : .5F + .75F * rough(u * 1.7 + seed, v * .8 + seed);
            out.vertex(matrix, (float) x, (float) y, (float) z).color(Mth.clamp(color.x, 0, 1), Mth.clamp(color.y, 0, 1), Mth.clamp(color.z, 0, 1), Mth.clamp(alpha * rough, 0, 1)).endVertex();
        }
    }
    /** Smooth value noise, 0 to 1. Gives plain shapes their uneven brightness. */
    public static float rough(double x, double y) {
        int ix = Mth.floor(x), iy = Mth.floor(y); double fx = x - ix, fy = y - iy; fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        return (float) Mth.lerp2(fx, fy, hash(ix, iy), hash(ix + 1, iy), hash(ix, iy + 1), hash(ix + 1, iy + 1));
    }
    private static double hash(int x, int y) { int h = x * 0x27D4EB2D ^ y * 0x165667B1; h = (h ^ h >>> 15) * 0x85EBCA6B; return ((h ^ h >>> 13) & 0xFFFF) / 65535D; }

    /** Ring in the plane of two perpendicular unit vectors, brightest at {@code radius} and gone {@code width} to either side. */
    public void ring(Vec3 at, Vec3 right, Vec3 ahead, double radius, double width, Vector3f color, float alpha) {
        if (alpha <= .003F) { return; } int steps = 56; double inner = Math.max(0, radius - width), outer = radius + width, arc = Math.max(1, Math.round(radius * 6.28)) / (double) steps;
        for (int i = 0; i < steps; i++) {
            var a = around(right, ahead, i * Math.PI * 2 / steps); var b = around(right, ahead, (i + 1) * Math.PI * 2 / steps);
            for (int side = -1; side <= 1; side += 2) {
                double edge = side < 0 ? inner : outer;
                vertex(at.add(a.scale(radius)), color, alpha, i * arc, 0); vertex(at.add(b.scale(radius)), color, alpha, (i + 1) * arc, 0);
                vertex(at.add(b.scale(edge)), color, border(alpha), (i + 1) * arc, side); vertex(at.add(a.scale(edge)), color, border(alpha), i * arc, side);
            }
        }
    }
    private static Vec3 around(Vec3 right, Vec3 ahead, double angle) { return right.scale(Math.cos(angle)).add(ahead.scale(Math.sin(angle))); }
    public void flatRing(Vec3 at, double radius, double width, Vector3f color, float alpha) { ring(at, new Vec3(1, 0, 0), new Vec3(0, 0, 1), radius, width, color, alpha); }

    /** Upright beam that turns to the camera and thins out towards its top. */
    public void beam(Vec3 at, double width, double height, Vector3f color, float alpha) {
        if (alpha <= .003F || width <= .001) { return; } var side = level(at).scale(width); int rows = 5;
        for (int row = 0; row < rows; row++) {
            double from = height * row / rows, to = height * (row + 1) / rows; float low = alpha * fall(row / (float) rows), high = alpha * fall((row + 1) / (float) rows); var a = at.add(0, from, 0); var b = at.add(0, to, 0);
            for (int sign = -1; sign <= 1; sign += 2) {
                vertex(a, color, low, 0, from); vertex(a.add(side.scale(sign)), color, border(low), sign, from);
                vertex(b.add(side.scale(sign)), color, border(high), sign, to); vertex(b, color, high, 0, to);
            }
            if (!rich) {
                var core = new Vector3f(color).lerp(WHITE, .55F);
                for (int sign = -1; sign <= 1; sign += 2) {
                    vertex(a, core, low, 0, from); vertex(a.add(side.scale(.35 * sign)), core, 0, sign, from); vertex(b.add(side.scale(.35 * sign)), core, 0, sign, to); vertex(b, core, high, 0, to);
                }
            }
        }
    }
    private static float fall(float share) { return (1 - share) * (1 - share * .35F); }

    /** Disc turned to the camera. */
    public void disc(Vec3 at, double radius, Vector3f color, float alpha) {
        if (alpha <= .003F || at.lengthSqr() < 1.0E-4) { return; } var right = level(at); disc(at, right, at.normalize().cross(right).normalize().scale(-1), radius, color, alpha);
    }
    public void flatDisc(Vec3 at, double radius, Vector3f color, float alpha) { if (alpha > .003F) { disc(at, new Vec3(1, 0, 0), new Vec3(0, 0, 1), radius, color, alpha); } }
    private void disc(Vec3 at, Vec3 right, Vec3 up, double radius, Vector3f color, float alpha) {
        var x = right.scale(radius); var y = up.scale(radius);
        if (rich) {
            vertex(at.subtract(x).subtract(y), color, alpha, -1, -1); vertex(at.add(x).subtract(y), color, alpha, 1, -1); vertex(at.add(x).add(y), color, alpha, 1, 1); vertex(at.subtract(x).add(y), color, alpha, -1, 1); return;
        }
        var core = new Vector3f(color).lerp(WHITE, .45F);
        for (int i = 0; i < 16; i++) {
            var a = around(x, y, i * Math.PI / 8); var b = around(x, y, (i + 1) * Math.PI / 8);
            vertex(at, core, alpha, 0, 0); vertex(at.add(a.scale(.75)), color, 0, i, 1); vertex(at.add(b.scale(.75)), color, 0, i + 1, 1); vertex(at, core, alpha, 0, 0);
        }
    }
    /** Line of light between two points, turned to the camera. Widths are measured from the middle to the side. */
    public void streak(Vec3 from, Vec3 to, double fromWidth, double toWidth, Vector3f color, float fromAlpha, float toAlpha, double start) {
        var along = to.subtract(from); double length = along.length(); if (length < 1.0E-4 || Math.max(fromAlpha, toAlpha) <= .003F) { return; }
        var side = along.cross(from.add(to)); if (side.lengthSqr() < 1.0E-8) { return; } side = side.normalize(); var a = side.scale(fromWidth); var b = side.scale(toWidth);
        for (int sign = -1; sign <= 1; sign += 2) {
            vertex(from, color, fromAlpha, start, 0); vertex(from.add(a.scale(sign)), color, border(fromAlpha), start, sign); vertex(to.add(b.scale(sign)), color, border(toAlpha), start + length, sign); vertex(to, color, toAlpha, start + length, 0);
        }
    }
    /** One hard-edged ray that narrows to a point, see SPIKE. The width is measured from the middle to the side. */
    public void spike(Vec3 from, Vec3 to, double width, Vector3f color, float alpha) {
        var side = to.subtract(from).cross(from.add(to)); if (side.lengthSqr() < 1.0E-10 || width <= .0003 || alpha <= .003F) { return; } side = side.normalize().scale(width); with(SPIKE, 0);
        if (rich) { vertex(from.subtract(side), color, alpha, 0, -1); vertex(from.add(side), color, alpha, 0, 1); vertex(to.add(side), color, alpha, 1, 1); vertex(to.subtract(side), color, alpha, 1, -1); return; }
        vertex(from.subtract(side), color, alpha, 0, -1); vertex(from.add(side), color, alpha, 0, 1); vertex(to, color, alpha, 1, 0); vertex(to, color, alpha, 1, 0);
    }
    /**
     * One hard-edged line through several places. Neighbouring pieces share the edge between them, so it bends and tapers without a
     * step. Widths are measured from the middle to the side, {@code rim} is added to them everywhere but at a point.
     */
    public void band(Vec3[] at, double[] wide, double rim, Vector3f color, float alpha) {
        var turn = across(at); if (turn == null || alpha <= .003F) { return; } with(SPIKE, 0);
        for (int i = 0; i + 1 < at.length; i++) {
            if (wide[i] <= 0 && wide[i + 1] <= 0) { continue; } var a = turn[i].scale(wide[i] <= 0 ? 0 : wide[i] + rim); var b = turn[i + 1].scale(wide[i + 1] <= 0 ? 0 : wide[i + 1] + rim);
            vertex(at[i].subtract(a), color, alpha, .1, -1); vertex(at[i].add(a), color, alpha, .1, 1); vertex(at[i + 1].add(b), color, alpha, .1, 1); vertex(at[i + 1].subtract(b), color, alpha, .1, -1);
        }
    }
    /** The way across a line at each of its places, turned to the camera and never flipped over between two of them; null if it has none. */
    public static Vec3[] across(Vec3[] at) {
        var turn = new Vec3[at.length];
        for (int i = 0; i < at.length; i++) {
            var run = at[Math.min(at.length - 1, i + 1)].subtract(at[i]).normalize().add(at[i].subtract(at[Math.max(0, i - 1)]).normalize()); var side = run.cross(at[i]); if (side.lengthSqr() < 1.0E-8) { return null; }
            turn[i] = side.normalize(); if (i > 0 && turn[i].dot(turn[i - 1]) < 0) { turn[i] = turn[i].scale(-1); }
        }
        return turn;
    }
    /** Light bursting out in all directions. Where a disc could only be a flat paper sun it is a star of eight solid rays, which gets smaller instead of paler. */
    public void rays(Vec3 at, double radius, Vector3f color, float alpha) {
        if (alpha <= .003F || at.lengthSqr() < 1.0E-4) { return; } if (rich) { material = RAYS; disc(at, radius, color, alpha); return; }
        double left = radius * Math.sqrt(Math.min(1, alpha)); var right = level(at); var up = at.normalize().cross(right).normalize(); Vector3f[] heat = {color, new Vector3f(color).lerp(WHITE, .85F)}; int salt = seed;
        for (int layer = 0; layer < 2; layer++) {
            var random = new Random(salt * 31L + 5);
            for (int i = 0; i < 8; i++) { double turn = (i + .5 * random.nextDouble()) * Math.PI / 4, reach = left * (i % 2 == 0 ? .58 + .20 * random.nextDouble() : .28 + .12 * random.nextDouble()); spike(at, at.add(around(right, up, turn).scale(reach * (layer == 0 ? 1 : .72))), left * (layer == 0 ? .050 : .026), heat[layer], 1); }
        }
        seed = salt;
    }
    /** Upright sheet over one stretch of floor. */
    public void sheet(Vec3 from, Vec3 to, double height, double start, double end, Vector3f color, float fromAlpha, float toAlpha) {
        if (Math.max(fromAlpha, toAlpha) <= .003F) { return; }
        vertex(from, color, fromAlpha, start, 0); vertex(to, color, toAlpha, end, 0); vertex(to.add(0, height, 0), color, border(toAlpha), end, 1); vertex(from.add(0, height, 0), color, border(fromAlpha), start, 1);
    }
    /** Fire around a body: a card that turns to the camera but stays upright, {@code behind} it as seen from there. */
    public void aura(Vec3 feet, double halfWidth, double height, double behind, Vector3f color, float alpha) {
        var side = level(feet).scale(halfWidth); var at = feet.add(new Vec3(feet.x, 0, feet.z).normalize().scale(behind)); int rows = rich ? 1 : 4;
        for (int row = 0; row < rows; row++) {
            double from = row / (double) rows, to = (row + 1) / (double) rows; float low = rich ? alpha : alpha * .45F * (float) (1 - from), high = rich ? alpha : alpha * .45F * (float) (1 - to);
            for (int sign = -1; sign <= 1; sign += 2) {
                vertex(at.add(0, height * from, 0), color, low, 0, from); vertex(at.add(side.scale(sign * (rich ? 1 : 1 - from * .6))).add(0, height * from, 0), color, border(low), sign, from);
                vertex(at.add(side.scale(sign * (rich ? 1 : 1 - to * .6))).add(0, height * to, 0), color, border(high), sign, to); vertex(at.add(0, height * to, 0), color, high, 0, to);
            }
        }
    }
    /** One triangle of a solid, already shaded. Its edges catch a little light. */
    public void facet(Vec3 a, Vec3 b, Vec3 c, Vector3f color, float alpha) { vertex(a, color, alpha, 1, 0); vertex(b, color, alpha, 0, 1); vertex(c, color, alpha, 0, 0); vertex(c, color, alpha, 0, 0); }
    /** A cloud of dust. The part close to the floor thins out, so it never ends in a straight line where it touches the ground. */
    public void puff(Vec3 at, double floor, double radius, Vector3f color, float alpha) {
        if (alpha <= .01F || at.lengthSqr() < .04) { return; } var right = level(at).scale(radius); var up = at.normalize().cross(level(at)).normalize().scale(-radius); double[] rows = {-1, -.5, 0, 1};
        for (int i = 0; i + 1 < rows.length; i++) {
            var low = at.add(up.scale(rows[i])); var high = at.add(up.scale(rows[i + 1])); float from = alpha * near(low.y - floor), to = alpha * near(high.y - floor);
            vertex(low.subtract(right), color, from, -1, rows[i]); vertex(low.add(right), color, from, 1, rows[i]); vertex(high.add(right), color, to, 1, rows[i + 1]); vertex(high.subtract(right), color, to, -1, rows[i + 1]);
        }
    }
    private static float near(double height) { return (float) (soft ? Mth.clamp(.6 + height * 1.6, .6, 1) : Mth.clamp(.12 + height * 2.6, .12, 1)); }
    /** Level direction that runs across the view of a point. */
    public static Vec3 level(Vec3 at) { var side = new Vec3(-at.z, 0, at.x); return side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize(); }
}
