package cn.saodg.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.function.Consumer;

/** Soft-edged light built from vertex gradients. Every shape fades to zero at its border, so nothing ends in a hard line. */
public final class GlowShapes {
    private static final Vector3f WHITE = new Vector3f(1, 1, 1);

    /** One additive batch that is hidden by blocks but never hides anything itself. Coordinates are camera-relative. */
    public static void draw(Consumer<BufferBuilder> shapes) {
        RenderSystem.enableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            shapes.accept(buffer); BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.defaultBlendFunc(); RenderSystem.disableBlend(); RenderSystem.enableCull(); RenderSystem.depthMask(true);
        }
    }
    /** Flat ring, brightest at {@code radius} and gone {@code width} to either side. */
    public static void ring(BufferBuilder out, Matrix4f matrix, Vec3 at, double radius, double width, Vector3f color, float alpha) {
        int steps = 72; double inner = Math.max(0, radius - width), outer = radius + width; if (alpha <= .003F) { return; }
        for (int i = 0; i < steps; i++) {
            double a = i * Math.PI * 2 / steps, b = (i + 1) * Math.PI * 2 / steps, ax = Math.cos(a), az = Math.sin(a), bx = Math.cos(b), bz = Math.sin(b);
            for (double edge : new double[] {inner, outer}) {
                vertex(out, matrix, at.x + ax * radius, at.y, at.z + az * radius, color, alpha); vertex(out, matrix, at.x + bx * radius, at.y, at.z + bz * radius, color, alpha);
                vertex(out, matrix, at.x + bx * edge, at.y, at.z + bz * edge, color, 0); vertex(out, matrix, at.x + ax * edge, at.y, at.z + az * edge, color, 0);
            }
        }
    }
    /** Upright beam facing the camera with a pale core, fading toward its sides and top. */
    public static void pillar(BufferBuilder out, Matrix4f matrix, Vec3 at, double width, double height, Vector3f color, float alpha) {
        var side = side(at); var core = new Vector3f(color).lerp(WHITE, .55F); if (alpha <= .003F) { return; }
        for (int layer = 0; layer < 2; layer++) {
            double w = layer == 0 ? width : width * .35; var tint = layer == 0 ? color : core;
            for (int sign = -1; sign <= 1; sign += 2) {
                vertex(out, matrix, at.x, at.y, at.z, tint, alpha); vertex(out, matrix, at.x + side.x * w * sign, at.y, at.z + side.z * w * sign, tint, 0);
                vertex(out, matrix, at.x + side.x * w * sign, at.y + height, at.z + side.z * w * sign, tint, 0); vertex(out, matrix, at.x, at.y + height, at.z, tint, 0);
            }
        }
    }
    /** Round glow facing the camera. */
    public static void glow(BufferBuilder out, Matrix4f matrix, Vec3 at, double radius, Vector3f color, float alpha) {
        var side = side(at); var up = at.normalize().cross(side).normalize(); if (alpha <= .003F) { return; }
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8, b = (i + 1) * Math.PI / 8;
            var p = at.add(side.scale(Math.cos(a) * radius)).add(up.scale(Math.sin(a) * radius)); var q = at.add(side.scale(Math.cos(b) * radius)).add(up.scale(Math.sin(b) * radius));
            vertex(out, matrix, at.x, at.y, at.z, color, alpha); vertex(out, matrix, p.x, p.y, p.z, color, 0); vertex(out, matrix, q.x, q.y, q.z, color, 0); vertex(out, matrix, at.x, at.y, at.z, color, alpha);
        }
    }
    private static Vec3 side(Vec3 at) { var side = new Vec3(-at.z, 0, at.x); return side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize(); }
    public static void vertex(BufferBuilder out, Matrix4f matrix, double x, double y, double z, Vector3f color, float alpha) {
        out.vertex(matrix, (float) x, (float) y, (float) z).color(color.x, color.y, color.z, Math.max(0, Math.min(1, alpha))).endVertex();
    }
    private GlowShapes() {}
}
