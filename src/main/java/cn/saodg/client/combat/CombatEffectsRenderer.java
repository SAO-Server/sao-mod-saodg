package cn.saodg.client.combat;

import cn.saodg.client.GlowPass;
import cn.saodg.client.LightBrush;
import cn.saodg.client.WorldStage;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.platform.forge.entity.DungeonEnemy;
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
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Draws ground zones, broken floor and the upright parts: edge light, casts, pillars, shards, shields. Zones and shields
 * use the combat_zone shader, or {@link ZonePainter} when a shader pack would swallow it.
 */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CombatEffectsRenderer {
    private static final double VIEW_RANGE = 80;
    private static final int SHELL_MODE = 6, SCAR_MODE = 7, SHELL_CELLS = 14;
    private static ShaderInstance shader;
    /** Warnings of this frame that wait until the glow has been laid over the picture. */
    private static Runnable warnings;
    private static final Vector3f WHITE = new Vector3f(1, 1, 1), PALE = new Vector3f(1, .96F, .86F), SOOT = new Vector3f(.035F, .025F, .025F);

    public static void shader(ShaderInstance loaded) { shader = loaded; }
    /** A shader pack is on or one of the two shaders failed to load: vanilla geometry and particles take over. */
    public static boolean plain() { return shader == null || !LightBrush.detailed(); }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) { SwordContact.beginFrame(); }
        warnings = null; var matrix = WorldStage.begin(event); if (matrix == null || CombatEffectsClient.CUES.isEmpty() && CombatEffectsClient.SHELLS.isEmpty() && !CombatEffectsClient.burning && !SwordContact.pending()) { if (matrix != null) { SightLines.clear(); LightBrush.spare(matrix, List.of()); } return; }
        var client = Minecraft.getInstance(); if (client.level == null) { return; }
        var camera = event.getCamera().getPosition(); float partial = event.getPartialTick(); int clock = CombatEffectsClient.clock; boolean plain = plain(), glow = GlowPass.collecting();
        List<CombatCue> cues = new ArrayList<>(); for (var cue : CombatEffectsClient.CUES.values()) { if (visible(event, cue, camera)) { cues.add(cue); } }
        SightLines.update(client, camera, CombatEffectsClient.CUES.values(), clock, partial); LightBrush.spare(matrix, SightLines.bodies());
        if (plain) {
            // Warnings go on top of whatever earlier attacks left on the floor.
            cues.sort(Comparator.comparing(CombatEffectsRenderer::warning));
            blended(true, () -> {
                plain(out -> { for (var cue : cues) { if (cue.scar(clock, partial) > 0) { scar(new Drape(out, matrix, camera, cue), cue, clock, partial); } } });
                plain(out -> { for (var cue : cues) { if (shown(cue, clock, partial)) { ZonePainter.paint(new Drape(out, matrix, camera, cue), cue, clock, partial, seconds(clock, partial)); } } });
                plain(out -> dust((at, floor, radius, color, alpha, seed) -> cloud(out, matrix, at, floor, radius, color, alpha * SightLines.left(at, SightLines.bodies()), seed), client, camera, cues, clock + partial, partial));
            });
        } else {
            GlowPass.paint(() -> blended(true, () -> {
                for (var cue : cues) { if (cue.scar(clock, partial) > 0 && !cue.bladeTrace()) { decal(matrix, camera, cue, clock, partial, SCAR_MODE); } }
                for (var cue : cues) { if (!warning(cue) && !(glow && fading(cue)) && shown(cue, clock, partial)) { decal(matrix, camera, cue, clock, partial, surface(cue)); } }
                // Draw the same tapered strokes in both paths. Vanilla alpha blending comes last in this pass.
                if (cues.stream().anyMatch(CombatCue::bladeTrace)) {
                    plain(out -> {
                        for (var cue : cues) {
                            if (cue.bladeTrace()) { scar(new Drape(out, matrix, camera, cue), cue, clock, partial); }
                        }
                    });
                }
            }));
            LightBrush.draw(matrix, brush -> dust((at, floor, radius, color, alpha, seed) -> brush.with(LightBrush.DUST, seed).puff(at, floor, radius, color, alpha), client, camera, cues, clock + partial, partial));
            // The next attack may already be announced while the dust of the last one still hangs there: it must stay readable.
            if (!glow) { blended(true, () -> { for (var cue : cues) { if (warning(cue)) { decal(matrix, camera, cue, clock, partial, surface(cue)); } } }); }
            else {
                // Glow must never wash a warning out, so all of it goes onto the finished picture, looking exactly as it does without glow.
                warnings = () -> {
                    blended(true, () -> { for (var cue : cues) { if (fading(cue)) { decal(matrix, camera, cue, clock, partial, 0); } } for (var cue : cues) { if (warning(cue)) { decal(matrix, camera, cue, clock, partial, surface(cue)); } } });
                    LightBrush.draw(matrix, brush -> { for (var cue : cues) { if (warning(cue) || fading(cue)) { BlastLight.edge(brush, client, camera, cue, clock, partial); } } });
                };
            }
        }
        GlowPass.paint(() -> blended(false, () -> {
            for (var entry : CombatEffectsClient.SHELLS.entrySet()) {
                Entity boss = client.level.getEntity(entry.getKey());
                float size = entry.getValue()[0] + (entry.getValue()[1] - entry.getValue()[0]) * partial; if (boss == null || size <= .001F) { continue; }
                if (plain) { plain(out -> plainShell(out, matrix, camera, boss, size, clock + partial, partial)); } else { shell(matrix, camera, boss, size, clock + partial, partial); }
                GlowPass.light(boss.getPosition(partial).add(0, boss.getBbHeight() * .5, 0).subtract(camera), 5, CombatPalette.SEAL.tint(), .55 * size);
            }
        }));
        if (cues.stream().anyMatch(cue -> Discharge.shown(cue, clock, partial))) { GlowPass.paint(() -> blended(false, () -> { for (var cue : cues) { if (Discharge.shown(cue, clock, partial)) { new Discharge(matrix, camera, cue, clock, partial).paint((bright, shapes) -> { float burn = glow ? bright : 1; RenderSystem.setShaderColor(burn, burn, burn, 1); try { plain(shapes); } finally { RenderSystem.setShaderColor(1, 1, 1, 1); } }); } } })); }
        LightBrush.draw(matrix, brush -> {
            for (Entity entity : client.level.entitiesForRendering()) { if (entity instanceof DungeonEnemy boss && boss.isAlive() && boss.sentinelPhase() == 3) { BlastLight.aura(brush, boss, camera, clock % 24000 + partial, partial); } }
            for (var cue : cues) { BlastLight.paint(brush, client, camera, cue, clock, partial); }
            SwordContact.paint(brush, camera);
        });
        if (plain) { blended(true, () -> plain(out -> { for (var cue : cues) { if (cue.mode != CombatCue.Mode.BLOCK && !cue.bladeTrace()) { ZonePainter.contour(new Drape(out, matrix, camera, cue), cue, clock, partial); } } })); }
    }
    /** After {@link GlowPass} has finished the picture. */
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void warnings(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || warnings == null) { return; }
        var shapes = warnings; warnings = null; shapes.run();
    }
    /** A charge stays a warning for everyone it has not reached yet. */
    private static boolean warning(CombatCue cue) { return cue.mode == CombatCue.Mode.WINDUP || cue.mode == CombatCue.Mode.DASH; }
    private static int surface(CombatCue cue) { return cue.mode == CombatCue.Mode.FADE ? 0 : cue.mode.ordinal(); }
    private static boolean fading(CombatCue cue) { return cue.mode == CombatCue.Mode.FADE; }
    /** After its burst an impact leaves only the scar and the dust; a stopped blow never touched the floor. */
    private static boolean shown(CombatCue cue, int clock, float partial) { return cue.mode != CombatCue.Mode.BLOCK && !cue.bladeTrace() && (cue.mode != CombatCue.Mode.IMPACT || cue.progress(clock, partial) < 1); }
    /** Transparent, hidden by blocks but hiding nothing. On the floor, offset toward the camera instead of lifting further: the decal keeps its place at any distance. */
    private static void blended(boolean floor, Runnable shapes) {
        RenderSystem.enableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull(); RenderSystem.enableBlend(); RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        if (floor) { RenderSystem.polygonOffset(-1, -8); RenderSystem.enablePolygonOffset(); }
        try { shapes.run(); }
        finally {
            RenderSystem.polygonOffset(0, 0); RenderSystem.disablePolygonOffset();
            RenderSystem.defaultBlendFunc(); RenderSystem.disableBlend(); RenderSystem.enableCull(); RenderSystem.depthMask(true);
        }
    }
    /** One batch of ordinary transparent quads with the vanilla colour shader, which every shader pack supports. */
    private static void plain(Consumer<BufferBuilder> shapes) {
        RenderSystem.defaultBlendFunc(); RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        shapes.accept(buffer); BufferUploader.drawWithShader(buffer.end());
    }
    private static boolean visible(RenderLevelStageEvent event, CombatCue cue, Vec3 camera) {
        // Its light reaches farther than the blow itself and must not go out when only the middle leaves the view.
        var origin = cue.effect.origin(); double range = cue.effect.zone().extent() * (GlowPass.collecting() ? 2.3 : 1) + GroundPatches.MARGIN + 1;
        return origin.distanceToSqr(camera) < (VIEW_RANGE + range) * (VIEW_RANGE + range)
                && event.getFrustum().isVisible(new AABB(origin.x - range, origin.y - 3, origin.z - range, origin.x + range, origin.y + 7, origin.z + range));
    }

    /** Share of the windup, burst or lane that is over. A charge is where its body is seen, not where the clock says. */
    static float progress(CombatCue cue, int clock, float partial) {
        if (cue.mode != CombatCue.Mode.DASH) { return cue.progress(clock, partial); }
        var level = Minecraft.getInstance().level; Entity body = level == null ? null : level.getEntity(cue.effect.entity()); if (body == null) { return cue.travelled(Double.NaN, clock, partial); }
        var way = body.getPosition(partial).subtract(cue.effect.origin()); return cue.travelled(way.x * cue.effect.facingX() + way.z * cue.effect.facingZ(), clock, partial);
    }
    /** Trade a clipped floor shield for the complete shoulder icon when the player is looking level. */
    static float floorSymbol(CombatCue cue) {
        var client = Minecraft.getInstance();
        if (cue.mode != CombatCue.Mode.WINDUP || !client.options.getCameraType().isFirstPerson() || client.level == null) { return 1; }
        var eye = client.gameRenderer.getMainCamera();
        float raised = GuardTell.visibility(cue.effect, eye.getPosition(), eye.getXRot());
        if (raised <= 0) { return 1; }
        var source = client.level.getEntity(cue.effect.entity());
        if (source == null || source.isInvisible()) { return 1; }
        var projection = RenderSystem.getProjectionMatrix();
        return 1 - raised * GuardTell.framedShare(cue.effect.origin().subtract(eye.getPosition()), new Vec3(eye.getLookVector()),
                new Vec3(eye.getLeftVector()), new Vec3(eye.getUpVector()), projection.m00(), projection.m11());
    }
    static WarningMark mark(CombatCue cue) {
        var effect = cue.effect;
        // Looking straight down has no level direction, but the top of the screen still points somewhere.
        var eyes = Minecraft.getInstance().gameRenderer.getMainCamera(); var look = eyes.getLookVector(); var up = eyes.getUpVector(); float down = Math.max(0, -look.y);
        double aheadX = look.x + up.x * down, aheadZ = look.z + up.z * down, level = Math.max(1.0E-4, Math.hypot(aheadX, aheadZ)); aheadX /= level; aheadZ /= level;
        // Off to the side of the picture upright means away from the eyes, not straight ahead.
        var mark = WarningMark.of(effect, aheadX, aheadZ);
        // Chosen once: a sign that slid along with the player would not look like part of the floor.
        if (cue.sign == null) { double[] at = CombatEffectsClient.local(effect, eyes.getPosition()); cue.sign = mark.stand(effect.zone(), at[0], at[1]); }
        mark = mark.at(cue.sign);
        var away = effect.point(mark.side(), mark.along()).subtract(eyes.getPosition());
        double far = Math.hypot(away.x, away.z), share = Math.max(0, Math.min(.8, (far - 1.5) / 4));
        if (share > 0) {
            mark = WarningMark.of(effect, aheadX * (1 - share) + away.x / far * share,
                    aheadZ * (1 - share) + away.z / far * share).at(cue.sign);
        }
        return mark.fitted(effect.zone(), away.length(), RenderSystem.getProjectionMatrix().m11());
    }
    /** Which kind of surface the shader draws, see Timing in combat_zone.fsh. */
    private static float pattern(CombatCue cue) { return cue.interruptible() ? 1 : cue.victory() ? 2 : cue.calm() ? 3 : 0; }

    private static void decal(Matrix4f matrix, Vec3 camera, CombatCue cue, int clock, float partial, int mode) {
        var effect = cue.effect; var zone = effect.zone(); var colors = mode == SCAR_MODE ? CombatPalette.embers(cue) : CombatPalette.floor(cue); if (cue.ground.patches().isEmpty()) { return; }
        var mark = mark(cue);
        shader.safeGetUniform("Zone").set((float) zone.shape().ordinal(), (float) zone.extent(), (float) zone.width(), (float) mode);
        var hot = cue.mode == CombatCue.Mode.IMPACT ? colors.blast() : colors.hot();
        float light = cue.floorLight(cue.age(clock, partial));
        // Its second value is how much of the broken floor is left.
        shader.safeGetUniform("Timing").set(mode == SCAR_MODE ? open(cue, clock, partial) : progress(cue, clock, partial), mode == SCAR_MODE ? cue.scar(clock, partial) : cue.opacity(clock, partial), seconds(clock, partial), mode == SCAR_MODE ? cue.interruptible() ? -1 : cue.run() : pattern(cue));
        shader.safeGetUniform("Mark").set((float) mark.side(), (float) mark.along(), (float) mark.size(), mark.answer().ordinal() + 1F);
        shader.safeGetUniform("Age").set(cue.age(clock, partial) / (mode == SCAR_MODE ? cue.lasting : 1), (cue.seed & 1023) * .173F, (float) mark.upSide(), (float) mark.upAlong()); shader.safeGetUniform("Hot").set(hot.x * light, hot.y * light, hot.z * light, FxSettings.flash());
        shader.safeGetUniform("Tint").set(colors.tint().x, colors.tint().y, colors.tint().z, floorSymbol(cue));
        RenderSystem.setShader(() -> shader);
        var buffer = Tesselator.getInstance().getBuilder(); buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR); LightBrush.count(cue.ground.patches().size() + cue.ground.steps().size());
        float x = (float) (effect.origin().x - camera.x), y = (float) (effect.origin().y - camera.y), z = (float) (effect.origin().z - camera.z);
        for (var patch : cue.ground.patches()) {
            ground(buffer, matrix, effect, x, y, z, patch.minX(), patch.y(), patch.minZ()); ground(buffer, matrix, effect, x, y, z, patch.minX(), patch.y(), patch.maxZ());
            ground(buffer, matrix, effect, x, y, z, patch.maxX(), patch.y(), patch.maxZ()); ground(buffer, matrix, effect, x, y, z, patch.maxX(), patch.y(), patch.minZ());
        }
        for (var step : cue.ground.steps()) {
            ground(buffer, matrix, effect, x, y, z, step.x(step.from()), step.bottom(), step.z(step.from()));
            ground(buffer, matrix, effect, x, y, z, step.x(step.to()), step.bottom(), step.z(step.to()));
            ground(buffer, matrix, effect, x, y, z, step.x(step.to()), step.top(), step.z(step.to()));
            ground(buffer, matrix, effect, x, y, z, step.x(step.from()), step.top(), step.z(step.from()));
        }
        BufferUploader.drawWithShader(buffer.end());
    }
    private static void ground(BufferBuilder out, Matrix4f matrix, CombatEffect effect, float x, float y, float z, float dx, float dy, float dz) {
        out.vertex(matrix, x + dx, y + dy, z + dz).uv(dz * effect.facingX() - dx * effect.facingZ(), dx * effect.facingX() + dz * effect.facingZ()).color(255, 255, 255, 255).endVertex();
    }
    /** All clouds of all cues in one go, farthest first, lit by the place they are in and by the blow that raised them. */
    private static void dust(BlastDust.Cloud out, Minecraft client, Vec3 camera, List<CombatCue> cues, float time, float partial) {
        List<BlastDust> puffs = new ArrayList<>(); for (var cue : cues) { puffs.addAll(cue.dust); } if (puffs.isEmpty()) { return; }
        puffs.sort(Comparator.comparingDouble(puff -> -puff.position(time - puff.born()).distanceToSqr(camera)));
        float day = client.level.getSkyDarken(partial), gamma = client.options.gamma().get().floatValue(), flash = FxSettings.flash(); var at = new BlockPos.MutableBlockPos();
        for (var puff : puffs) {
            // Rolling against a step it is inside the block for a moment, where there is no light: the air above counts too.
            var place = puff.position(time - puff.born()); int block = 0, sky = 0;
            for (int up = 0; up < 2; up++) { at.set(place.x, place.y + .3 + up, place.z); block = Math.max(block, client.level.getBrightness(LightLayer.BLOCK, at)); sky = Math.max(sky, client.level.getBrightness(LightLayer.SKY, at)); }
            puff.paint(out, camera, time, BlastDust.brightness(block, sky, day, gamma), flash);
        }
    }
    /** A cloud without the mod's shaders. One large lump would stand in front of the sky like a brown sun, so it is a handful of small ones that drift apart as it swells and shrink as it thins. */
    private static void cloud(BufferBuilder out, Matrix4f matrix, Vec3 at, double floor, double radius, Vector3f color, float alpha, int seed) {
        if (alpha <= .01F || at.lengthSqr() < .04) { return; } if (radius < .4) { lump(out, matrix, at, floor, radius, color, alpha, seed); return; }
        var right = LightBrush.level(at); double left = .30 + .70 * Math.sqrt(Math.min(1, alpha / .7F));
        for (int i = 0; i < 6; i++) {
            double turn = seed * .7 + i * 2.39996, away = radius * (.16 + .13 * i), size = radius * (.40 - .035 * i) * left; float shade = .93F + .05F * (i % 3);
            lump(out, matrix, at.add(right.scale(Math.cos(turn) * away)).add(0, Math.sin(turn) * away * .62, 0), floor, size, new Vector3f(color).mul(shade), Math.min(.92F, alpha * 1.25F + .10F), seed + i * 37);
        }
    }
    /** A soft lump with an uneven rim, lighter on top, thin where it touches the floor. */
    private static void lump(BufferBuilder out, Matrix4f matrix, Vec3 at, double floor, double radius, Vector3f color, float alpha, int seed) {
        if (alpha <= .01F || at.lengthSqr() < .04) { return; } int spokes = 10; var right = LightBrush.level(at); var up = right.cross(at.normalize()).normalize(); if (up.y < 0) { up = up.scale(-1); }
        double[][] ring = new double[spokes + 1][]; for (int i = 0; i <= spokes; i++) { double turn = i % spokes * Math.PI * 2 / spokes, far = radius * (.72 + .50 * LightBrush.rough(Math.cos(turn) * 1.7 + seed, Math.sin(turn) * 1.7 + seed * .7)); ring[i] = new double[] {Math.cos(turn) * far, Math.sin(turn) * far}; }
        for (int i = 0; i < spokes; i++) { for (int band = 0; band < 2; band++) {
            double in = band * .66, end = band == 0 ? .66 : 1; float near = band == 0 ? 1 : .88F, rim = band == 0 ? .88F : 0;
            puff(out, matrix, at, right, up, ring[i], in, floor, color, alpha * near, radius); puff(out, matrix, at, right, up, ring[i], end, floor, color, alpha * rim, radius);
            puff(out, matrix, at, right, up, ring[i + 1], end, floor, color, alpha * rim, radius); puff(out, matrix, at, right, up, ring[i + 1], in, floor, color, alpha * near, radius);
        } }
    }
    private static void puff(BufferBuilder out, Matrix4f matrix, Vec3 at, Vec3 right, Vec3 up, double[] spoke, double share, double floor, Vector3f color, float alpha, double radius) {
        var corner = at.add(right.scale(spoke[0] * share)).add(up.scale(spoke[1] * share)); float shade = (float) (.90 + .16 * spoke[1] * share / radius), left = (float) Math.max(0, Math.min(1, .12 + (corner.y - floor) * 2.6));
        quad(out, matrix, corner.x, corner.y, corner.z, new Vector3f(color).mul(shade), alpha * left);
    }
    private static float seconds(int clock, float partial) { return ((clock % 24000) + partial) / 20F; }

    /** Share of the struck floor that has broken open: outwards within two ticks, or as far as a charge has come. */
    private static float open(CombatCue cue, int clock, float partial) { return cue.mode == CombatCue.Mode.DASH ? Math.min(1, progress(cue, clock, partial)) : Math.min(1, .45F + cue.age(clock, partial) * .4F); }
    /** Cracks open outwards at once, glow while the stone is hot and stay as dark scars in broken floor. */
    private static void scar(Drape floor, CombatCue cue, int clock, float partial) {
        if (cue.swept()) { SweepTrace.paint(floor, cue, clock, partial); return; }
        if (cue.cleave != null) {
            cue.cleave.paint(floor, cue, cue.age(clock, partial), cue.scar(clock, partial));
            return;
        }
        float age = cue.age(clock, partial), left = cue.scar(clock, partial), open = open(cue, clock, partial), glare = (.35F + .65F * FxSettings.flash()) * cue.floorLight(age); var embers = CombatPalette.embers(cue); if (!cue.interruptible()) { ZonePainter.broken(floor, cue, open, left); }
        for (var crack : cue.cracks()) {
            if (crack.from() > open) { continue; } float since = age - (cue.run() == 0 ? 0 : cue.run() * (float) SentinelCharge.reached(crack.from())), heat = Math.max(CombatCue.alight(since), cue.interruptible() ? .78F * (float) Math.exp(-since * .09) : .42F * (float) Math.exp(-since * .16)) * glare;
            strip(floor.tint(SOOT, .40F * left), crack, 2.6); strip(floor.tint(SOOT, .90F * left), crack, 1);
            if (heat > 0) { strip(floor.tint(new Vector3f(embers.tint()).lerp(embers.hot(), Math.min(1, heat * 1.5F)), Math.min(1, heat * 1.6F) * .85F * (1 - (float) crack.from() * .5F)), crack, .62); strip(floor.tint(new Vector3f(embers.hot()).lerp(WHITE, .5F), heat * heat * .8F * (1 - (float) crack.from())), crack, .26); }
        }
    }
    static void strip(Drape floor, ZoneShapes.Crack crack, double wide) {
        double dx = crack.toSide() - crack.side(), dz = crack.toAlong() - crack.along(), length = Math.max(1.0E-6, Math.hypot(dx, dz)), nx = -dz / length * wide / 2, nz = dx / length * wide / 2, a = crack.width(), b = crack.toWidth();
        floor.quad(crack.side() - nx * a, crack.along() - nz * a, 1, crack.toSide() - nx * b, crack.toAlong() - nz * b, 1, crack.toSide() + nx * b, crack.toAlong() + nz * b, 1, crack.side() + nx * a, crack.along() + nz * a, 1);
    }

    private static void shell(Matrix4f matrix, Vec3 camera, Entity boss, float size, float time, float partial) {
        var center = boss.getPosition(partial).add(0, boss.getBbHeight() * .5, 0).subtract(camera); double radius = Math.max(boss.getBbWidth(), boss.getBbHeight()) * .5 + .75;
        double grown = radius * (.75 + .25 * size); boolean light = FxSettings.quality() == FxSettings.LIGHT; int rows = light ? 14 : 20, columns = light ? 28 : 40; LightBrush.count(rows * columns);
        shader.safeGetUniform("Zone").set(0F, 1F, 0F, (float) SHELL_MODE); shader.safeGetUniform("Timing").set(size, size, (time % 24000) / 20F, 0F);
        var tint = CombatPalette.SEAL.tint(); shader.safeGetUniform("Tint").set(tint.x, tint.y, tint.z, 1F);
        // A shell can be the only surface drawn, before any decal sets the shared shader uniforms.
        var hot = CombatPalette.SEAL.hot();
        shader.safeGetUniform("Hot").set(hot.x, hot.y, hot.z, FxSettings.flash());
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
        double facing = normal.dot(at.normalize()), rim = 1 - Math.abs(facing), poles = Math.cos(latitude);
        // Red tells the near side from the far one. Cells narrow toward the poles, so their lines fade there; the rim light still closes the sphere.
        out.vertex(matrix, (float) at.x, (float) at.y, (float) at.z)
                .uv((float) (column / (double) columns * SHELL_CELLS), (float) (latitude / (Math.PI * 2) * SHELL_CELLS + time * .004))
                .color(facing < 0 ? 255 : 0, (int) (255 * Math.min(1, poles * 1.4)), 255, (int) (255 * rim * rim)).endVertex();
    }
    /** The same shield from plain quads: rim light on a sphere, and the cell walls as thin strips across it. */
    private static void plainShell(BufferBuilder out, Matrix4f matrix, Vec3 camera, Entity boss, float size, float time, float partial) {
        var center = boss.getPosition(partial).add(0, boss.getBbHeight() * .5, 0).subtract(camera); double radius = (Math.max(boss.getBbWidth(), boss.getBbHeight()) * .5 + .75) * (.75 + .25 * size); int rows = 20, columns = 40;
        var tint = CombatPalette.SEAL.tint(); var wall = new Vector3f(tint).lerp(WHITE, .6F);
        for (int row = 0; row < rows; row++) { for (int column = 0; column < columns; column++) {
            for (int corner = 0; corner < 4; corner++) {
                var normal = sphere((column + (corner >= 2 ? 1 : 0)) / (double) columns * Math.PI * 2, ((row + (corner == 1 || corner == 2 ? 1 : 0)) / (double) rows - .5) * Math.PI); var at = center.add(normal.scale(radius));
                double rim = 1 - Math.abs(normal.dot(at.normalize())); quad(out, matrix, at.x, at.y, at.z, tint, (float) (rim * rim * .75 + .03) * size);
            }
        } }
        double turn = Math.PI * 2 / SHELL_CELLS, corner = 1 / Math.sqrt(3), step = Math.sqrt(3) / 2, drift = time * .004 % (step * 2);
        for (int j = -6; j <= 6; j++) { for (int i = 0; i < SHELL_CELLS; i++) { for (int k = 0; k < 3; k++) {
            double u = i + ((j & 1) == 0 ? 0 : .5), v = j * step - drift, a = (k - .5) * Math.PI / 3, b = a + Math.PI / 3, from = (v + Math.sin(a) * corner) * turn, to = (v + Math.sin(b) * corner) * turn;
            if (Math.max(Math.abs(from), Math.abs(to)) > 1.32) { continue; }
            var p = sphere((u + Math.cos(a) * corner) * turn, from); var q = sphere((u + Math.cos(b) * corner) * turn, to); var side = p.cross(q.subtract(p)).normalize().scale(.022);
            var near = center.add(p.scale(radius)); var far = center.add(q.scale(radius)); float alpha = (float) (.5 + .45 * (1 - Math.abs(p.dot(near.normalize())))) * size * (float) Math.min(1, (1.32 - Math.abs(from)) * 4);
            quad(out, matrix, near.x - side.x, near.y - side.y, near.z - side.z, wall, alpha); quad(out, matrix, far.x - side.x, far.y - side.y, far.z - side.z, wall, alpha);
            quad(out, matrix, far.x + side.x, far.y + side.y, far.z + side.z, wall, alpha); quad(out, matrix, near.x + side.x, near.y + side.y, near.z + side.z, wall, alpha);
        } } }
    }
    private static void quad(BufferBuilder out, Matrix4f matrix, double x, double y, double z, Vector3f color, float alpha) {
        out.vertex(matrix, (float) x, (float) y, (float) z).color(color.x, color.y, color.z, Math.max(0, Math.min(1, alpha))).endVertex();
    }
    private static Vec3 sphere(double longitude, double latitude) { return new Vec3(Math.cos(latitude) * Math.cos(longitude), Math.sin(latitude), Math.cos(latitude) * Math.sin(longitude)); }
    private CombatEffectsRenderer() {}
}
