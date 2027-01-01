package cn.saodg.client;

import cn.saodg.client.combat.CombatEffectsClient;
import cn.saodg.client.combat.FxSettings;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What stands in an open portal: a way that leads somewhere instead of a painted pane. Sheets of current hang at different
 * depths behind the frame and slide against each other as the player walks past; the frame burns and lights the wall it is
 * set in. The pane of {@link PortalModel} stays underneath and is all there is with a shader pack or at the lowest quality.
 */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class PortalEffects {
    private static final int LIMIT = 12, SCAN_TICKS = 40, FADE_IN = 16;
    private static final double RANGE = 56, FADE_FROM = 40, PLANE = .09;
    /** Sheets from back to front: blocks behind the frame, strength, share of the pale colour. */
    private static final double[][] SHEETS = {{3.2, .55, .10}, {1.5, .75, .35}, {.55, .80, .70}};

    /** One pane: its low corner across and up from the middle of the opening, and which sides are open, as in {@link PortalModel.Pane}. */
    private record Cell(double across, double up, int open) {}
    /** @param half half of its longer side */
    private record Opening(Vec3 middle, boolean alongX, List<Cell> cells, java.util.Set<BlockPos> places, double wide, double tall, double half, BlockState state, long scanned, int born, int seed) {}
    private static final Map<BlockPos, Opening> OPENINGS = new LinkedHashMap<>();
    private static Level observed;

    /** Called for random panes near the player, which finds every opening within a moment. */
    public static void track(Level level, BlockPos pos, BlockState state) {
        if (observed != level) { OPENINGS.clear(); observed = level; } long now = level.getGameTime();
        for (var opening : OPENINGS.values()) { if (opening.state == state && now - opening.scanned < SCAN_TICKS && opening.places.contains(pos)) { return; } }
        var places = PortalModel.cells(level, pos, state); boolean alongX = PortalModel.alongX(state); var low = pos; int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (var at : places) { int a = alongX ? at.getX() : at.getZ(); minA = Math.min(minA, a); maxA = Math.max(maxA, a); minY = Math.min(minY, at.getY()); maxY = Math.max(maxY, at.getY()); if (at.compareTo(low) < 0) { low = at; } }
        double middleA = (minA + maxA + 1) / 2.0, middleY = (minY + maxY + 1) / 2.0; List<Cell> cells = new ArrayList<>(); var sides = PortalModel.sides(state);
        for (var at : places) { int open = 0; for (int i = 0; i < 4; i++) { if (!places.contains(at.relative(sides[i]))) { open |= 1 << i; } } cells.add(new Cell((alongX ? at.getX() : at.getZ()) - middleA, at.getY() - middleY, open)); }
        var middle = alongX ? new Vec3(middleA, middleY, pos.getZ() + .5) : new Vec3(pos.getX() + .5, middleY, middleA); double wide = maxA - minA + 1, tall = maxY - minY + 1;
        var before = OPENINGS.get(low); int born = before == null ? CombatEffectsClient.clock() : before.born;
        OPENINGS.put(low, new Opening(middle, alongX, cells, places, wide, tall, Math.max(wide, tall) / 2, state, now, born, low.hashCode()));
        while (OPENINGS.size() > LIMIT) { OPENINGS.remove(OPENINGS.keySet().iterator().next()); }
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) { if (event.getLevel() == observed) { OPENINGS.clear(); observed = null; } }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var matrix = WorldStage.begin(event); if (matrix == null || OPENINGS.isEmpty()) { return; }
        var client = Minecraft.getInstance(); if (client.level == null || client.level != observed) { OPENINGS.clear(); observed = client.level; return; }
        long now = client.level.getGameTime(); var camera = event.getCamera().getPosition(); float time = now % 24000 + event.getPartialTick(); int quality = FxSettings.quality();
        // Panes far away are no longer reported, so an opening stays known until it is out of range or gone.
        OPENINGS.entrySet().removeIf(entry -> entry.getValue().middle.distanceTo(camera) > RANGE + 8 || client.level.getBlockState(entry.getKey()) != entry.getValue().state);
        LightBrush.draw(matrix, brush -> {
            for (var opening : OPENINGS.values()) {
                double distance = opening.middle.distanceTo(camera); if (distance > RANGE) { continue; } float fade = (float) (Math.min(1, (RANGE - distance) / (RANGE - FADE_FROM)) * Math.min(1, (CombatEffectsClient.clock() - opening.born + event.getPartialTick()) / FADE_IN));
                new Portal(brush, opening, camera, time, fade).draw(quality);
            }
        });
    }

    /** One opening, seen from the side the camera is on. */
    private static final class Portal {
        private final LightBrush brush;
        private final Opening opening;
        private final Vec3 middle;
        private final double side, ahead, across, up;
        private final float time, fade;
        private final Vector3f deep, hue, pale;

        Portal(LightBrush brush, Opening opening, Vec3 camera, float time, float fade) {
            this.brush = brush; this.opening = opening; this.time = time; this.fade = fade; middle = opening.middle.subtract(camera);
            double through = opening.alongX ? middle.z : middle.x; side = through > 0 ? -1 : 1; ahead = Math.max(.35, Math.abs(through)); across = opening.alongX ? middle.x : middle.z; up = middle.y;
            boolean blood = opening.state.is(SaodgRegistries.BLOOD_PORTAL.get());
            deep = blood ? new Vector3f(.52F, .10F, .62F) : new Vector3f(.08F, .36F, .66F); hue = blood ? new Vector3f(.92F, .26F, .90F) : new Vector3f(.16F, .78F, .92F); pale = blood ? new Vector3f(1, .74F, .98F) : new Vector3f(.72F, 1, .96F);
        }
        /** A point of the opening, {@code out} blocks in front of its middle plane. */
        private Vec3 point(double a, double y, double out) { return opening.alongX ? new Vec3(middle.x + a, middle.y + y, middle.z + side * out) : new Vec3(middle.x + side * out, middle.y + y, middle.z + a); }

        void draw(int quality) {
            float breath = .9F + .1F * (float) Math.sin(time * .07 + opening.seed);
            for (int face = -1; face <= 1; face += 2) { GlowPass.light(point(0, -opening.tall * .12, 1.1 * face * side), opening.half * 1.5 + 1.6, hue, .62 * breath * fade); }
            if (LightBrush.detailed() && quality > 0) {
                sheet(LightBrush.VOID, 7, deep, fade, 1);
                for (int i = quality > 1 ? 0 : 1; i < SHEETS.length; i++) { sheet(LightBrush.SWIRL, SHEETS[i][0], new Vector3f(hue).lerp(pale, (float) SHEETS[i][2]), (float) SHEETS[i][1] * fade, i + 2); }
            }
            for (var cell : opening.cells) { rim(cell, breath); }
            motes();
        }
        /** The whole opening once more, its pattern moved the way something {@code behind} blocks back would move. */
        private void sheet(int material, double behind, Vector3f color, float alpha, int seed) {
            brush.with(material, opening.seed + seed * 37); double far = behind / ahead;
            for (var cell : opening.cells) { for (int i = 0; i < 4; i++) {
                double a = cell.across + (i == 1 || i == 2 ? 1 : 0), y = cell.up + (i > 1 ? 1 : 0); brush.vertex(point(a, y, PLANE), color, alpha, (a + (a + across) * far) / (opening.half * (1 + far)), (y + (y + up) * far) / (opening.half * (1 + far)));
            } }
        }
        /** Burning edge along the frame, torn inwards. */
        private void rim(Cell cell, float breath) {
            for (int i = 0; i < 4; i++) {
                if ((cell.open & 1 << i) == 0) { continue; } boolean upright = i < 2; double inwards = i % 2 == 0 ? 1 : -1, a0 = cell.across + (i == 1 ? 1 : 0), y0 = cell.up + (i == 3 ? 1 : 0), a1 = upright ? a0 : a0 + 1, y1 = upright ? y0 + 1 : y0, start = upright ? y0 : a0;
                double wide = .34, a = upright ? inwards * wide : 0, y = upright ? 0 : inwards * wide; brush.with(LightBrush.RING, opening.seed + i * 19); float power = .95F * breath * fade;
                brush.vertex(point(a0, y0, PLANE + .01), hue, power, start, 0); brush.vertex(point(a1, y1, PLANE + .01), hue, power, start + 1, 0);
                brush.vertex(point(a1 + a, y1 + y, PLANE + .01), hue, LightBrush.detailed() ? power : 0, start + 1, 1); brush.vertex(point(a0 + a, y0 + y, PLANE + .01), hue, LightBrush.detailed() ? power : 0, start, 1);
                brush.with(LightBrush.STREAK, opening.seed + i * 23).streak(point(a0, y0, PLANE + .02), point(a1, y1, PLANE + .02), .045, .045, pale, power, power, start);
            }
        }
        /** Lights that are drawn into it from both sides, faster the closer they come. */
        private void motes() {
            int count = Math.round((float) Math.min(26, 7 + opening.cells.size() * 1.1) * FxSettings.density());
            for (int i = 0; i < count; i++) {
                double beat = time * (.014 + .005 * (i % 3)) + i * .618, share = beat - Math.floor(beat); var random = new Random((long) Math.floor(beat) * 7919 + i * 131L + opening.seed);
                double angle = random.nextDouble() * Math.PI * 2, far = .55 + .75 * random.nextDouble(), way = random.nextBoolean() ? 1 : -1, size = .016 + .022 * random.nextDouble(); float power = (float) Math.sin(Math.PI * Math.pow(share, .7)) * fade;
                brush.with(LightBrush.STREAK, i * 7).streak(path(angle, far, way, Math.max(0, share - .06)), path(angle, far, way, share), size * .2, size, new Vector3f(pale).lerp(hue, (float) share), power * .1F, power, i);
            }
        }
        private Vec3 path(double angle, double far, double way, double share) {
            double pull = 1 - .75 * share * share, turned = angle + share * share * 2.2; return point(Math.cos(turned) * far * opening.wide * .5 * pull, Math.sin(turned) * far * opening.tall * .5 * pull, way * (.12 + 1.5 * (1 - share) * (1 - share * .4)));
        }
    }
    private PortalEffects() {}
}
