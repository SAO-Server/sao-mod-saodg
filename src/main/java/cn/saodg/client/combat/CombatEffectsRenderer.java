package cn.saodg.client.combat;

import cn.saodg.client.GlowShapes;
import cn.saodg.platform.forge.network.CombatEffect;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Random;

/** Draws ground zones with the combat_zone shader, plus the upright parts: edge light, casts, pillars, shards, shields. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CombatEffectsRenderer {
    private static final double VIEW_RANGE = 80;
    private static final int SHELL_MODE = 6, SHELL_CELLS = 14;
    private static ShaderInstance shader;
    private record Palette(Vector3f tint, Vector3f hot) {}
    private static final Palette HEAVY = palette(0xFF5A1F, 0xFF1A10), INTERRUPTIBLE = palette(0xFFC23A, 0xFF7A1A), BOSS = palette(0xF01C3C, 0xFF7A26);
    private static final Palette BROKEN = palette(0x4FE4FF, 0xE6FCFF), NORMAL = palette(0x9A5CFF, 0x9A5CFF), STARRED = palette(0xFFC94A, 0xFFF0B8);
    private static final Palette SEAL = palette(0xA873FF, 0xE4D2FF), RESUME = palette(0xFFD15C, 0xFFF6DA), ENRAGE = palette(0xFF2A12, 0xFFB04A);

    public static void shader(ShaderInstance loaded) { shader = loaded; }
    private static Palette palette(int tint, int hot) { return new Palette(rgb(tint), rgb(hot)); }
    private static Vector3f rgb(int color) { return new Vector3f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F); }
    private static Palette palette(CombatCue cue) {
        if (cue.mode == CombatCue.Mode.BREAK) { return BROKEN; }
        return switch (cue.effect.style()) {
            case HEAVY -> HEAVY; case INTERRUPTIBLE -> INTERRUPTIBLE; case BOSS -> BOSS; case NORMAL -> NORMAL;
            case STARRED -> STARRED; case SEAL -> SEAL; case RESUME -> RESUME; case ENRAGE -> ENRAGE;
        };
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || CombatEffectsClient.CUES.isEmpty() && CombatEffectsClient.SHELLS.isEmpty()) { return; }
        var client = Minecraft.getInstance(); if (client.level == null || shader == null) { return; }
        var camera = event.getCamera().getPosition(); var matrix = event.getPoseStack().last().pose(); float partial = event.getPartialTick();
        int clock = CombatEffectsClient.clock;
        RenderSystem.enableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
        try {
            // Offset toward the camera instead of lifting further: the decal keeps its place on the floor at any distance.
            RenderSystem.polygonOffset(-1, -8); RenderSystem.enablePolygonOffset();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            for (var cue : CombatEffectsClient.CUES.values()) { if (visible(event, cue, camera)) { decal(client, matrix, camera, cue, clock, partial); } }
            RenderSystem.polygonOffset(0, 0); RenderSystem.disablePolygonOffset();
            for (var entry : CombatEffectsClient.SHELLS.entrySet()) {
                Entity boss = client.level.getEntity(entry.getKey());
                float size = entry.getValue()[0] + (entry.getValue()[1] - entry.getValue()[0]) * partial;
                if (boss != null && size > .001F) { shell(matrix, camera, boss, size, clock + partial, partial); }
            }
        } finally {
            RenderSystem.polygonOffset(0, 0); RenderSystem.disablePolygonOffset();
            RenderSystem.defaultBlendFunc(); RenderSystem.disableBlend(); RenderSystem.enableCull(); RenderSystem.depthMask(true);
        }
        GlowShapes.draw(out -> { for (var cue : CombatEffectsClient.CUES.values()) { if (visible(event, cue, camera)) { upright(client, out, matrix, camera, cue, clock, partial); } } });
    }
    private static boolean visible(RenderLevelStageEvent event, CombatCue cue, Vec3 camera) {
        var origin = cue.effect.origin(); double range = cue.effect.zone().extent() + GroundPatches.MARGIN + 1;
        return origin.distanceToSqr(camera) < (VIEW_RANGE + range) * (VIEW_RANGE + range)
                && event.getFrustum().isVisible(new AABB(origin.x - range, origin.y - 3, origin.z - range, origin.x + range, origin.y + 7, origin.z + range));
    }

    private static void decal(Minecraft client, Matrix4f matrix, Vec3 camera, CombatCue cue, int clock, float partial) {
        var effect = cue.effect; var zone = effect.zone(); var colors = palette(cue); if (cue.ground.patches().isEmpty()) { return; }
        int mode = cue.mode == CombatCue.Mode.FADE ? 0 : cue.mode.ordinal();
        shader.safeGetUniform("Zone").set((float) zone.shape().ordinal(), (float) zone.extent(), (float) zone.width(), (float) mode);
        shader.safeGetUniform("Timing").set(cue.progress(clock, partial), cue.opacity(clock, partial), seconds(clock, partial), effect.style() == CombatEffect.Style.INTERRUPTIBLE ? 1F : 0F);
        // The vanilla accessibility switch for lightning covers this flash too.
        shader.safeGetUniform("Hot").set(colors.hot.x, colors.hot.y, colors.hot.z, client.options.hideLightningFlash().get() ? .25F : 1F);
        shader.safeGetUniform("Tint").set(colors.tint.x, colors.tint.y, colors.tint.z, 1F);
        RenderSystem.setShader(() -> shader);
        var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float x = (float) (effect.origin().x - camera.x), y = (float) (effect.origin().y - camera.y), z = (float) (effect.origin().z - camera.z);
        for (var patch : cue.ground.patches()) {
            ground(buffer, matrix, effect, x, y, z, patch.minX(), patch.y(), patch.minZ()); ground(buffer, matrix, effect, x, y, z, patch.minX(), patch.y(), patch.maxZ());
            ground(buffer, matrix, effect, x, y, z, patch.maxX(), patch.y(), patch.maxZ()); ground(buffer, matrix, effect, x, y, z, patch.maxX(), patch.y(), patch.minZ());
        }
        BufferUploader.drawWithShader(buffer.end());
    }
    private static void ground(BufferBuilder out, Matrix4f matrix, CombatEffect effect, float x, float y, float z, float dx, float dy, float dz) {
        out.vertex(matrix, x + dx, y + dy, z + dz).uv(dz * effect.facingX() - dx * effect.facingZ(), dx * effect.facingX() + dz * effect.facingZ()).color(255, 255, 255, 255).endVertex();
    }
    private static float seconds(int clock, float partial) { return ((clock % 24000) + partial) / 20F; }

    /** Everything standing on the ground, additive: reads at eye level, where a flat decal is seen edge-on. */
    private static void upright(Minecraft client, BufferBuilder out, Matrix4f matrix, Vec3 camera, CombatCue cue, int clock, float partial) {
        var effect = cue.effect; var colors = palette(cue); float progress = Math.min(1, cue.progress(clock, partial)), opacity = cue.opacity(clock, partial);
        float left = 1 - progress; var origin = effect.origin().subtract(camera);
        switch (cue.mode) {
            case WINDUP, FADE -> {
                float heat = progress * progress; var color = new Vector3f(colors.tint).lerp(colors.hot, heat);
                curtain(out, matrix, camera, cue, .20F + .38F * heat, color, (.24F + .28F * heat) * opacity);
                var source = client.level.getEntity(effect.entity());
                if (effect.style() == CombatEffect.Style.INTERRUPTIBLE && source != null) {
                    var at = CombatEffectsClient.orb(source, partial).subtract(camera); float beat = 1 + .08F * (float) Math.sin((clock + partial) * .9F);
                    GlowShapes.glow(out, matrix, at, (.30F + .42F * progress) * beat, color, .55F * opacity); GlowShapes.glow(out, matrix, at, (.10F + .17F * progress) * beat, new Vector3f(1, .96F, .86F), .95F * opacity);
                }
            }
            case IMPACT -> curtain(out, matrix, camera, cue, (effect.style() == CombatEffect.Style.BOSS ? 1.15F : .8F) * (1 - left * left * .6F), colors.hot, .42F * left * left);
            case DASH -> curtain(out, matrix, camera, cue, .4F, colors.hot, .30F * opacity);
            case BREAK -> shards(out, matrix, CombatEffectsClient.chest(client.level, effect).subtract(camera), cue, 26, 1.5F, BROKEN, clock, partial);
            case ARRIVAL -> {
                float width = (float) effect.zone().extent(); boolean boss = effect.style() == CombatEffect.Style.BOSS;
                GlowShapes.pillar(out, matrix, origin, width * (.62F - .45F * progress), (boss ? 9 : 3.4F) * Math.min(1, progress * 5), colors.tint, .5F * left * left);
            }
            case SHOCKWAVE -> {
                if (effect.kind() != CombatEffect.Kind.DEFEAT) { return; }
                boolean boss = effect.style() == CombatEffect.Style.BOSS;
                GlowShapes.pillar(out, matrix, origin, (boss ? 1.5F : .45F) * left, boss ? 16 : 5, boss ? RESUME.tint : colors.tint, .6F * left * left);
                shards(out, matrix, origin.add(0, boss ? 1.5 : 1, 0), cue, boss ? 110 : 34, boss ? 4.4F : 1.9F, boss ? BROKEN : STARRED, clock, partial);
            }
        }
    }

    private static void curtain(BufferBuilder out, Matrix4f matrix, Vec3 camera, CombatCue cue, float height, Vector3f color, float alpha) {
        var effect = cue.effect; var points = effect.zone().outline(.4); int size = points.size();
        double baseX = effect.origin().x - camera.x, baseY = effect.origin().y - camera.y, baseZ = effect.origin().z - camera.z;
        for (int i = 0; i < size; i++) {
            var a = points.get(i); var b = points.get((i + 1) % size);
            var from = effect.point(a[0], a[1]).subtract(effect.origin()); var to = effect.point(b[0], b[1]).subtract(effect.origin());
            float low = cue.ground.height(from.x, from.z), high = cue.ground.height(to.x, to.z);
            // Skip the riser between two floor levels: a slanted strip there reads as a tear.
            if (Math.abs(low - high) > .6F) { continue; }
            GlowShapes.vertex(out, matrix, baseX + from.x, baseY + low, baseZ + from.z, color, alpha); GlowShapes.vertex(out, matrix, baseX + to.x, baseY + high, baseZ + to.z, color, alpha);
            GlowShapes.vertex(out, matrix, baseX + to.x, baseY + high + height, baseZ + to.z, color, 0); GlowShapes.vertex(out, matrix, baseX + from.x, baseY + low + height, baseZ + from.z, color, 0);
        }
    }
    /** Polygons thrown outward that slow, drift up, tumble and glint. Fully determined by the cue's seed and age. */
    private static void shards(BufferBuilder out, Matrix4f matrix, Vec3 at, CombatCue cue, int count, float reach, Palette colors, int clock, float partial) {
        var random = new Random(cue.seed); float t = cue.age(clock, partial) / cue.length(), age = cue.age(clock, partial); double thrown = 1 - Math.exp(-3.4 * t);
        for (int i = 0; i < count; i++) {
            double yaw = random.nextDouble() * Math.PI * 2, lift = random.nextDouble() * 1.5 - .5, flat = Math.sqrt(Math.max(0, 1 - Math.min(1, lift * lift)));
            double distance = reach * (.35 + random.nextDouble() * .65) * thrown;
            var center = at.add(Math.cos(yaw) * flat * distance, lift * distance * .8 + .5 * t * t, Math.sin(yaw) * flat * distance);
            double life = .55 + random.nextDouble() * .45, size = (.07 + random.nextDouble() * .15) * Math.sqrt(reach / 1.6) * Math.max(0, 1 - Math.pow(t / life, 3));
            double tilt = random.nextDouble() * 6.28 + age * (random.nextDouble() - .5) * .5, turn = random.nextDouble() * 6.28 + age * (random.nextDouble() - .5) * .7;
            float glint = (float) Math.pow(Math.abs(Math.sin(turn)), 6); boolean pale = random.nextInt(5) == 0;
            if (size <= 0) { continue; }
            var u = new Vec3(Math.cos(turn), Math.sin(tilt) * .6, Math.sin(turn)).normalize(); var v = u.cross(new Vec3(Math.sin(tilt), Math.cos(tilt), .3)).normalize();
            var color = new Vector3f(pale ? colors.hot : colors.tint).lerp(new Vector3f(1, 1, 1), glint * .6F); float alpha = .78F + .22F * glint;
            double skew = random.nextDouble() * .8 - .4;
            var a = center.add(u.scale(size)); var b = center.add(u.scale(-size * .7)).add(v.scale(size * (.6 + skew))); var c = center.add(u.scale(-size * .5)).add(v.scale(-size * .9));
            GlowShapes.vertex(out, matrix, a.x, a.y, a.z, color, alpha); GlowShapes.vertex(out, matrix, b.x, b.y, b.z, color, alpha * .8F); GlowShapes.vertex(out, matrix, c.x, c.y, c.z, color, alpha * .45F); GlowShapes.vertex(out, matrix, c.x, c.y, c.z, color, alpha * .45F);
        }
    }

    private static void shell(Matrix4f matrix, Vec3 camera, Entity boss, float size, float time, float partial) {
        var center = boss.getPosition(partial).add(0, boss.getBbHeight() * .5, 0).subtract(camera); double radius = Math.max(boss.getBbWidth(), boss.getBbHeight()) * .5 + .75;
        double grown = radius * (.75 + .25 * size) ; int rows = 20, columns = 40;
        shader.safeGetUniform("Zone").set(0F, 1F, 0F, (float) SHELL_MODE); shader.safeGetUniform("Timing").set(size, size, (time % 24000) / 20F, 0F);
        shader.safeGetUniform("Tint").set(SEAL.tint.x, SEAL.tint.y, SEAL.tint.z, 1F); shader.safeGetUniform("Hot").set(SEAL.hot.x, SEAL.hot.y, SEAL.hot.z, 1F);
        RenderSystem.setShader(() -> shader);
        var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int row = 0; row < rows; row++) { for (int column = 0; column < columns; column++) {
            shellVertex(buffer, matrix, center, grown, row, column, rows, columns, time); shellVertex(buffer, matrix, center, grown, row + 1, column, rows, columns, time);
            shellVertex(buffer, matrix, center, grown, row + 1, column + 1, rows, columns, time); shellVertex(buffer, matrix, center, grown, row, column + 1, rows, columns, time);
        } }
        BufferUploader.drawWithShader(buffer.end());
    }
    private static void shellVertex(BufferBuilder out, Matrix4f matrix, Vec3 center, double radius, int row, int column, int rows, int columns, float time) {
        double latitude = (row / (double) rows - .5) * Math.PI, longitude = column / (double) columns * Math.PI * 2;
        var normal = new Vec3(Math.cos(latitude) * Math.cos(longitude), Math.sin(latitude), Math.cos(latitude) * Math.sin(longitude)); var at = center.add(normal.scale(radius));
        double rim = 1 - Math.abs(normal.dot(at.normalize())), poles = Math.cos(latitude);
        // Cells narrow toward the poles, so their lines fade there; the rim light still closes the sphere.
        out.vertex(matrix, (float) at.x, (float) at.y, (float) at.z)
                .uv((float) (column / (double) columns * SHELL_CELLS), (float) (latitude / (Math.PI * 2) * SHELL_CELLS + time * .004))
                .color(255, (int) (255 * Math.min(1, poles * 1.4)), 255, (int) (255 * Math.min(1, rim * rim * .95 + .03))).endVertex();
    }
    private CombatEffectsRenderer() {}
}
