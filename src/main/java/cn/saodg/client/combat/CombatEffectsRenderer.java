package cn.saodg.client.combat;

import cn.saodg.client.GlowShapes;
import cn.saodg.client.ShaderPacks;
import cn.saodg.client.WorldStage;
import cn.saodg.platform.forge.network.CombatEffect;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Draws ground zones, broken floor and the upright parts: edge light, casts, pillars, shards, shields. Zones and shields
 * use the combat_zone shader, or {@link ZonePainter} when a shader pack would swallow it.
 */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CombatEffectsRenderer {
    private static final double VIEW_RANGE = 80;
    private static final int SHELL_MODE = 6, SHELL_CELLS = 14;
    private static ShaderInstance shader;
    private static final Vector3f WHITE = new Vector3f(1, 1, 1), PALE = new Vector3f(1, .96F, .86F), SOOT = new Vector3f(.035F, .025F, .025F), EMBER = new Vector3f(1, .42F, .10F);

    public static void shader(ShaderInstance loaded) { shader = loaded; }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var matrix = WorldStage.begin(event); if (matrix == null || CombatEffectsClient.CUES.isEmpty() && CombatEffectsClient.SHELLS.isEmpty()) { return; }
        var client = Minecraft.getInstance(); if (client.level == null) { return; }
        var camera = event.getCamera().getPosition(); float partial = event.getPartialTick(); int clock = CombatEffectsClient.clock; boolean plain = shader == null || ShaderPacks.active();
        List<CombatCue> cues = new ArrayList<>(); for (var cue : CombatEffectsClient.CUES.values()) { if (visible(event, cue, camera)) { cues.add(cue); } }
        // Warnings go on top of whatever earlier attacks left on the floor.
        cues.sort(Comparator.comparing(cue -> cue.mode == CombatCue.Mode.WINDUP));
        RenderSystem.enableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend();
        try {
            // Offset toward the camera instead of lifting further: the decal keeps its place on the floor at any distance.
            RenderSystem.polygonOffset(-1, -8); RenderSystem.enablePolygonOffset();
            plain(out -> { for (var cue : cues) { if (cue.scar(clock, partial) > 0) { scar(new Drape(out, matrix, camera, cue), cue, clock, partial); } } });
            if (plain) { plain(out -> { for (var cue : cues) { if (cue.progress(clock, partial) < 1 || cue.mode != CombatCue.Mode.IMPACT) { ZonePainter.paint(new Drape(out, matrix, camera, cue), cue, clock, partial, seconds(clock, partial)); } } }); }
            else {
                RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                for (var cue : cues) { decal(matrix, camera, cue, clock, partial); }
            }
            RenderSystem.polygonOffset(0, 0); RenderSystem.disablePolygonOffset();
            for (var entry : CombatEffectsClient.SHELLS.entrySet()) {
                Entity boss = client.level.getEntity(entry.getKey());
                float size = entry.getValue()[0] + (entry.getValue()[1] - entry.getValue()[0]) * partial; if (boss == null || size <= .001F) { continue; }
                if (plain) { plain(out -> plainShell(out, matrix, camera, boss, size, clock + partial, partial)); }
                else { RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA); shell(matrix, camera, boss, size, clock + partial, partial); }
            }
        } finally {
            RenderSystem.polygonOffset(0, 0); RenderSystem.disablePolygonOffset();
            RenderSystem.defaultBlendFunc(); RenderSystem.disableBlend(); RenderSystem.enableCull(); RenderSystem.depthMask(true);
        }
        GlowShapes.draw(out -> { for (var cue : cues) { upright(client, out, matrix, camera, cue, clock, partial); } });
    }
    /** One batch of ordinary transparent quads with the vanilla colour shader, which every shader pack supports. */
    private static void plain(Consumer<BufferBuilder> shapes) {
        RenderSystem.defaultBlendFunc(); RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        shapes.accept(buffer); BufferUploader.drawWithShader(buffer.end());
    }
    private static boolean visible(RenderLevelStageEvent event, CombatCue cue, Vec3 camera) {
        var origin = cue.effect.origin(); double range = cue.effect.zone().extent() + GroundPatches.MARGIN + 1;
        return origin.distanceToSqr(camera) < (VIEW_RANGE + range) * (VIEW_RANGE + range)
                && event.getFrustum().isVisible(new AABB(origin.x - range, origin.y - 3, origin.z - range, origin.x + range, origin.y + 7, origin.z + range));
    }

    private static void decal(Matrix4f matrix, Vec3 camera, CombatCue cue, int clock, float partial) {
        var effect = cue.effect; var zone = effect.zone(); var colors = CombatPalette.of(cue); if (cue.ground.patches().isEmpty()) { return; }
        if (cue.mode == CombatCue.Mode.IMPACT && cue.progress(clock, partial) >= 1) { return; }
        int mode = cue.mode == CombatCue.Mode.FADE ? 0 : cue.mode.ordinal();
        shader.safeGetUniform("Zone").set((float) zone.shape().ordinal(), (float) zone.extent(), (float) zone.width(), (float) mode);
        var hot = cue.mode == CombatCue.Mode.IMPACT || cue.mode == CombatCue.Mode.DASH ? colors.blast() : colors.hot();
        shader.safeGetUniform("Timing").set(cue.progress(clock, partial), cue.opacity(clock, partial), seconds(clock, partial), cue.interruptible() ? 1F : cue.victory() ? 2F : 0F);
        shader.safeGetUniform("Age").set(cue.age(clock, partial)); shader.safeGetUniform("Hot").set(hot.x, hot.y, hot.z, FxSettings.flash());
        shader.safeGetUniform("Tint").set(colors.tint().x, colors.tint().y, colors.tint().z, 1F);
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

    /** Cracks open outwards within three ticks, glow while the stone is hot and stay as dark scars. */
    private static void scar(Drape floor, CombatCue cue, int clock, float partial) {
        float age = cue.age(clock, partial), left = cue.scar(clock, partial), open = Math.min(1, age / 3), heat = Math.max(0, 1 - age / 15) * (.35F + .65F * FxSettings.flash());
        for (var crack : cue.cracks()) {
            if (crack.from() > open) { continue; }
            strip(floor.tint(SOOT, .40F * left), crack, 2.6); strip(floor.tint(SOOT, .90F * left), crack, 1);
            if (heat > 0) { strip(floor.tint(EMBER, heat * .85F * (1 - (float) crack.from() * .5F)), crack, .62); strip(floor.tint(PALE, heat * heat * .8F * (1 - (float) crack.from())), crack, .26); }
        }
    }
    private static void strip(Drape floor, ZoneShapes.Crack crack, double wide) {
        double dx = crack.toSide() - crack.side(), dz = crack.toAlong() - crack.along(), length = Math.max(1.0E-6, Math.hypot(dx, dz)), nx = -dz / length * wide / 2, nz = dx / length * wide / 2, a = crack.width(), b = crack.toWidth();
        floor.quad(crack.side() - nx * a, crack.along() - nz * a, 1, crack.toSide() - nx * b, crack.toAlong() - nz * b, 1, crack.toSide() + nx * b, crack.toAlong() + nz * b, 1, crack.side() + nx * a, crack.along() + nz * a, 1);
    }

    /** Everything standing on the ground, additive: reads at eye level, where a flat decal is seen edge-on. */
    private static void upright(Minecraft client, BufferBuilder out, Matrix4f matrix, Vec3 camera, CombatCue cue, int clock, float partial) {
        var effect = cue.effect; var colors = CombatPalette.of(cue); float progress = Math.min(1, cue.progress(clock, partial)), opacity = cue.opacity(clock, partial);
        float left = 1 - progress; var origin = effect.origin().subtract(camera);
        switch (cue.mode) {
            case WINDUP, FADE -> {
                float heat = progress * progress; var color = new Vector3f(colors.tint()).lerp(colors.hot(), heat);
                curtain(out, matrix, camera, cue, .22F + .42F * heat, color, (.26F + .30F * heat) * opacity);
                var source = client.level.getEntity(effect.entity());
                if (cue.interruptible() && source != null) {
                    var at = CombatEffectsClient.orb(source, partial).subtract(camera); float beat = 1 + .08F * (float) Math.sin((clock + partial) * .9F);
                    GlowShapes.glow(out, matrix, at, (.30F + .42F * progress) * beat, color, .55F * opacity); GlowShapes.glow(out, matrix, at, (.10F + .17F * progress) * beat, WHITE, .95F * opacity);
                }
            }
            // A sheet of light shoots up along the edge as the blow lands, taller than a player for a boss' slam.
            case IMPACT -> curtain(out, matrix, camera, cue, (cue.boss() ? effect.zone().shape() == cn.saodg.domain.encounter.AttackZone.Shape.CIRCLE ? 2.4F : 1.4F : .9F) * (1 - left * left * left * .7F), colors.blast(), .55F * left * left * left * (.4F + .6F * FxSettings.flash()));
            case DASH -> curtain(out, matrix, camera, cue, .4F, colors.blast(), .30F * opacity);
            case BREAK -> shards(out, matrix, CombatEffectsClient.chest(client.level, effect).subtract(camera), cue, 26, 1.5F, CombatPalette.BROKEN, clock, partial);
            case ARRIVAL -> {
                float width = (float) effect.zone().extent(); boolean boss = effect.style() == CombatEffect.Style.BOSS;
                GlowShapes.pillar(out, matrix, origin, width * (.62F - .45F * progress), (boss ? 9 : 3.4F) * Math.min(1, progress * 5), colors.tint(), .5F * left * left);
            }
            case SHOCKWAVE -> {
                if (effect.kind() != CombatEffect.Kind.DEFEAT) { return; }
                boolean boss = cue.boss();
                GlowShapes.pillar(out, matrix, origin, (boss ? 1.5F : .45F) * left, boss ? 16 : 5, colors.tint(), .6F * left * left);
                shards(out, matrix, origin.add(0, boss ? 1.5 : 1, 0), cue, boss ? 110 : 34, boss ? 4.4F : 1.9F, boss ? CombatPalette.BROKEN : CombatPalette.STARRED, clock, partial);
            }
        }
    }

    private static void curtain(BufferBuilder out, Matrix4f matrix, Vec3 camera, CombatCue cue, float height, Vector3f color, float alpha) {
        var effect = cue.effect; var points = cue.rim(); int size = points.size(); if (alpha <= .003F) { return; }
        double baseX = effect.origin().x - camera.x, baseY = effect.origin().y - camera.y, baseZ = effect.origin().z - camera.z;
        var base = new Vec3[size]; for (int i = 0; i < size; i++) { var flat = effect.point(points.get(i)[0], points.get(i)[1]).subtract(effect.origin()); base[i] = flat.add(0, cue.ground.height(flat.x, flat.z), 0); }
        for (int i = 0; i < size; i++) {
            var from = base[i]; var to = base[(i + 1) % size];
            // Skip the riser between two floor levels: a slanted strip there reads as a tear.
            if (Math.abs(from.y - to.y) > .6) { continue; }
            float near = alpha * level(base, i), far = alpha * level(base, (i + 1) % size);
            GlowShapes.vertex(out, matrix, baseX + from.x, baseY + from.y, baseZ + from.z, color, near); GlowShapes.vertex(out, matrix, baseX + to.x, baseY + to.y, baseZ + to.z, color, far);
            GlowShapes.vertex(out, matrix, baseX + to.x, baseY + to.y + height, baseZ + to.z, color, 0); GlowShapes.vertex(out, matrix, baseX + from.x, baseY + from.y + height, baseZ + from.z, color, 0);
        }
    }
    /** 0 where the floor steps up or down, 1 a few points away, so the light ends softly there instead of with a hard side. */
    private static float level(Vec3[] base, int at) {
        for (int step = 1; step <= 4; step++) {
            if (Math.abs(base[(at + step) % base.length].y - base[at].y) > .6 || Math.abs(base[(at + base.length - step) % base.length].y - base[at].y) > .6) { return (step - 1) / 4F; }
        }
        return 1;
    }
    /** Polygons thrown outward that slow, drift up, tumble and glint. Fully determined by the cue's seed and age. */
    private static void shards(BufferBuilder out, Matrix4f matrix, Vec3 at, CombatCue cue, int count, float reach, CombatPalette colors, int clock, float partial) {
        count = Math.round(count * new float[] {0, .6F, 1}[FxSettings.quality()]);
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
            var color = new Vector3f(pale ? colors.hot() : colors.tint()).lerp(WHITE, glint * .6F); float alpha = .78F + .22F * glint;
            double skew = random.nextDouble() * .8 - .4;
            var a = center.add(u.scale(size)); var b = center.add(u.scale(-size * .7)).add(v.scale(size * (.6 + skew))); var c = center.add(u.scale(-size * .5)).add(v.scale(-size * .9));
            GlowShapes.vertex(out, matrix, a.x, a.y, a.z, color, alpha); GlowShapes.vertex(out, matrix, b.x, b.y, b.z, color, alpha * .8F); GlowShapes.vertex(out, matrix, c.x, c.y, c.z, color, alpha * .45F); GlowShapes.vertex(out, matrix, c.x, c.y, c.z, color, alpha * .45F);
        }
    }

    private static void shell(Matrix4f matrix, Vec3 camera, Entity boss, float size, float time, float partial) {
        var center = boss.getPosition(partial).add(0, boss.getBbHeight() * .5, 0).subtract(camera); double radius = Math.max(boss.getBbWidth(), boss.getBbHeight()) * .5 + .75;
        double grown = radius * (.75 + .25 * size) ; int rows = 20, columns = 40;
        shader.safeGetUniform("Zone").set(0F, 1F, 0F, (float) SHELL_MODE); shader.safeGetUniform("Timing").set(size, size, (time % 24000) / 20F, 0F);
        var tint = CombatPalette.SEAL.tint(); shader.safeGetUniform("Tint").set(tint.x, tint.y, tint.z, 1F);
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
    /** The same shield from plain quads: rim light on a sphere, and the cell walls as thin strips across it. */
    private static void plainShell(BufferBuilder out, Matrix4f matrix, Vec3 camera, Entity boss, float size, float time, float partial) {
        var center = boss.getPosition(partial).add(0, boss.getBbHeight() * .5, 0).subtract(camera); double radius = (Math.max(boss.getBbWidth(), boss.getBbHeight()) * .5 + .75) * (.75 + .25 * size); int rows = 20, columns = 40;
        var tint = CombatPalette.SEAL.tint(); var wall = new Vector3f(tint).lerp(WHITE, .6F);
        for (int row = 0; row < rows; row++) { for (int column = 0; column < columns; column++) {
            for (int corner = 0; corner < 4; corner++) {
                var normal = sphere((column + (corner >= 2 ? 1 : 0)) / (double) columns * Math.PI * 2, ((row + (corner == 1 || corner == 2 ? 1 : 0)) / (double) rows - .5) * Math.PI); var at = center.add(normal.scale(radius));
                double rim = 1 - Math.abs(normal.dot(at.normalize())); GlowShapes.vertex(out, matrix, at.x, at.y, at.z, tint, (float) (rim * rim * .75 + .05) * size);
            }
        } }
        double turn = Math.PI * 2 / SHELL_CELLS, corner = 1 / Math.sqrt(3), step = Math.sqrt(3) / 2, drift = time * .004 % (step * 2);
        for (int j = -6; j <= 6; j++) { for (int i = 0; i < SHELL_CELLS; i++) { for (int k = 0; k < 3; k++) {
            double u = i + ((j & 1) == 0 ? 0 : .5), v = j * step - drift, a = (k - .5) * Math.PI / 3, b = a + Math.PI / 3, from = (v + Math.sin(a) * corner) * turn, to = (v + Math.sin(b) * corner) * turn;
            if (Math.max(Math.abs(from), Math.abs(to)) > 1.32) { continue; }
            var p = sphere((u + Math.cos(a) * corner) * turn, from); var q = sphere((u + Math.cos(b) * corner) * turn, to); var side = p.cross(q.subtract(p)).normalize().scale(.022);
            var near = center.add(p.scale(radius)); var far = center.add(q.scale(radius)); float alpha = (float) (.5 + .45 * (1 - Math.abs(p.dot(near.normalize())))) * size * (float) Math.min(1, (1.32 - Math.abs(from)) * 4);
            GlowShapes.vertex(out, matrix, near.x - side.x, near.y - side.y, near.z - side.z, wall, alpha); GlowShapes.vertex(out, matrix, far.x - side.x, far.y - side.y, far.z - side.z, wall, alpha);
            GlowShapes.vertex(out, matrix, far.x + side.x, far.y + side.y, far.z + side.z, wall, alpha); GlowShapes.vertex(out, matrix, near.x + side.x, near.y + side.y, near.z + side.z, wall, alpha);
        } } }
    }
    private static Vec3 sphere(double longitude, double latitude) { return new Vec3(Math.cos(latitude) * Math.cos(longitude), Math.sin(latitude), Math.cos(latitude) * Math.sin(longitude)); }
    private CombatEffectsRenderer() {}
}
