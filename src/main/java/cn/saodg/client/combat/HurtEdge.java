package cn.saodg.client.combat;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * This player was hit: a cut runs along the edge of the picture on the side the blow came from, white hot and then red, with a
 * little red bleeding in behind it, all gone within eight ticks. Straight ahead is the top edge, behind them the bottom one, and it
 * turns with the view. It lies below everything written on the screen and touches neither its middle nor the attacker.
 */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
final class HurtEdge {
    static final float LIFE = 8;
    private static final int LIMIT = 4, CUTS = 30;
    /** A blow from behind is shown this much higher, in pixels of the interface: above the hotbar, health and armour, not underneath. */
    private static final float SHELF = 36;
    /** The red the pack interface shows the direction of a hit in. */
    private static final int DARK = 0x24030A, DEEP = 0xB8081A, HOT = 0xF01C2A, CORE = 0xFF4A3C, PALE = 0xFFDCD0, BLEED = 0xC4060F;
    /** The pack interface shows it for damage of every kind. With it installed there is no second one, and a player who has switched it off there wants none. */
    private static final class Pack { static final boolean DRAWS = found(); private static boolean found() { var mod = ModList.get().getModFileById("sao_interface_packui"); return mod != null && Files.exists(mod.getFile().findResource("cn/saomod/saoui/forge/packui/lowhp/PackHitDirection.class")); } }
    /** @param x direction from the player to where the blow came from, level, one long */
    private record Hit(double x, double z, int born, int seed) {}
    private static final List<Hit> HITS = new ArrayList<>();
    /** Contacts further apart than this many ticks are two blows, and one that has been matched is not matched again. */
    private static final int TOGETHER = 3;
    private static int clock, matched;

    static void clear() { HITS.clear(); }
    static void tick(int now) {
        clock = now; HITS.removeIf(hit -> clock - hit.born() >= LIFE);
        // The blow and the contact travel in two messages, and either may be the first.
        if (!HITS.isEmpty() && clock - HITS.get(HITS.size() - 1).born() <= TOGETHER && drawnElsewhere()) { HITS.remove(HITS.size() - 1); }
    }
    /** Whether the combat mod has a picture for this blow already: a guard that held or broke, or its own cut. It notes that on the player, and one cue per blow is enough. */
    private static boolean drawnElsewhere() {
        var player = Minecraft.getInstance().player; if (player == null) { return false; } var contact = player.getPersistentData().getCompound("sao_duel"); int number = contact.getInt("seq");
        if (number == matched || Math.abs(player.tickCount - contact.getInt("tick")) > TOGETHER || !told(contact.getString("fx"), contact.getBoolean("drawn"))) { return false; } matched = number; return true;
    }
    static boolean told(String kind, boolean drawn) { return kind.equals("block") || kind.equals("break") || kind.equals("hurt") && drawn; }
    static void add(double x, double z, int now) {
        double length = Math.hypot(x, z); if (length < 1.0E-4 || Pack.DRAWS || drawnElsewhere()) { return; }
        if (HITS.size() >= LIMIT) { HITS.remove(0); } HITS.add(new Hit(x / length, z / length, now, now * 31 + HITS.size() * 7));
    }
    /** Where that is as seen by someone looking this way: 0 straight ahead, then clockwise. */
    static float bearing(double x, double z, float yaw) { double look = Math.toRadians(yaw), sin = Math.sin(look), cos = Math.cos(look); return (float) Math.atan2(-x * cos - z * sin, z * cos - x * sin); }

    @SubscribeEvent public static void render(RenderGuiEvent.Pre event) {
        var client = Minecraft.getInstance(); if (HITS.isEmpty() || client.player == null || client.options.hideGui) { return; }
        var graphics = event.getGuiGraphics(); var out = graphics.bufferSource().getBuffer(RenderType.gui()); var matrix = graphics.pose().last().pose(); float yaw = client.gameRenderer.getMainCamera().getYRot(), flash = FxSettings.flash(); int quality = FxSettings.quality();
        for (var hit : HITS) { new Edge(out, matrix, graphics.guiWidth(), graphics.guiHeight(), bearing(hit.x(), hit.z(), yaw)).draw(clock - hit.born() + event.getPartialTick(), hit.seed(), flash, quality); }
        graphics.flush();
    }

    /** A stretch of the picture's edge: t runs along it, n points into the picture, both in heights of the screen. */
    private static final class Edge {
        private final VertexConsumer out;
        private final Matrix4f matrix;
        private final float unit, x, y, tx, ty, nx, ny, above;

        Edge(VertexConsumer out, Matrix4f matrix, int width, int height, float angle) {
            this.out = out; this.matrix = matrix; unit = height; float a = width * .5F, b = height * .5F, dx = Mth.sin(angle), dy = -Mth.cos(angle);
            // A frame with round corners: it lies against all four sides and leans across from one to the next.
            float px = Math.abs(dx) / a, py = Math.abs(dy) / b, far = (float) Math.pow(Math.pow(px, 5) + Math.pow(py, 5), -.2); x = a + dx * far; y = b + dy * far;
            float gx = Math.signum(dx) * (float) Math.pow(px * far, 4) / a, gy = Math.signum(dy) * (float) Math.pow(py * far, 4) / b, length = Mth.sqrt(gx * gx + gy * gy); nx = -gx / length; ny = -gy / length; tx = -ny; ty = nx; above = SHELF / height * Math.max(0, -ny) * Math.max(0, -ny);
        }
        void draw(float age, int seed, float flash, int quality) {
            if (age < 0 || age >= LIFE) { return; } float left = 1 - age / LIFE; int way = (seed & 1) == 0 ? 1 : -1;
            if (quality > FxSettings.LIGHT) { bleed(.52F * flash * (float) Math.pow(left, 1.7) * Math.min(1, .55F + age * .45F)); }
            slash(age, way, .074F + above, .70F, .058F, seed, flash);
            // A short one after it, as if dragged along by the weapon.
            if (quality > FxSettings.LIGHT) { slash(age - .8F, way, .148F + above, .38F, .024F, seed + 5, flash); }
            splinters(age, way, seed);
        }
        private void bleed(float alpha) {
            int columns = 18, rows = 5; float wide = .60F, deep = .24F;
            for (int i = 0; i < columns; i++) { for (int k = 0; k < rows; k++) {
                float u0 = i * 2F / columns - 1, u1 = (i + 1) * 2F / columns - 1, v0 = k / (float) rows, v1 = (k + 1) / (float) rows;
                quad(u0 * wide, v0 * deep - .02F, u1 * wide, v0 * deep - .02F, u1 * wide, v1 * deep - .02F, u0 * wide, v1 * deep - .02F, BLEED, alpha * soft(u0, v0), alpha * soft(u1, v0), alpha * soft(u1, v1), alpha * soft(u0, v1));
            } }
        }
        private static float soft(float u, float v) { float far = Math.max(0, 1 - u * u - v * v * .9F); return far * far; }
        /** One cut, drawn from one end to the other, that cools down and closes again from where it began. */
        private void slash(float age, int way, float in, float length, float width, int seed, float flash) {
            if (age <= 0) { return; } float head = out((age + .35F) / 1.7F), tail = .92F * ease((age - 2.4F) / 5.2F), hot = Math.max(0, 1 - age / 2.6F), left = (float) Math.pow(1 - Mth.clamp((age - 1.5F) / (LIFE - 1.5F), 0, 1), .8); if (head - tail < .02F) { return; }
            float[][] path = new float[CUTS + 1][];
            for (int i = 0; i <= CUTS; i++) {
                float p = Mth.lerp(i / (float) CUTS, tail, head), s = (p - .5F) * length, rough = 1 + .16F * Mth.sin(p * 23 + seed) + .10F * Mth.sin(p * 51 + seed * 3);
                float lens = (float) Math.pow(Math.max(0, 4 * p * (1 - p)), .85) * Math.min(1, (1 - i / (float) CUTS) * 5 + .10F) * Math.min(1, i * .22F + .05F); path[i] = new float[] {way * s, in + s * .13F + s * s * .55F, width * lens * rough * (.42F + .58F * hot + .10F * left)};
            }
            strip(path, 2.3F, 0, DARK, .42F * left); strip(path, 3, 0, DEEP, .50F * left * (.4F + .6F * flash)); strip(path, 1, .55F, HOT, .95F * left); strip(path, .62F, .3F, CORE, left); strip(path, .44F, .35F, PALE, Math.min(1, hot * 2) * (.25F + .75F * flash) * left);
        }
        /** @param solid how much of its middle does not fade */
        private void strip(float[][] path, float scale, float solid, int color, float alpha) {
            if (alpha <= .01F) { return; }
            for (int i = 0; i < path.length - 1; i++) {
                float[] a = path[i], b = path[i + 1]; float wa = a[2] * scale * .5F, wb = b[2] * scale * .5F;
                for (int side = -1; side <= 1; side += 2) {
                    quad(a[0], a[1], b[0], b[1], b[0], b[1] + side * wb * solid, a[0], a[1] + side * wa * solid, color, alpha, alpha, alpha, alpha); quad(a[0], a[1] + side * wa * solid, b[0], b[1] + side * wb * solid, b[0], b[1] + side * wb, a[0], a[1] + side * wa, color, alpha, alpha, 0, 0);
                }
            }
        }
        /** Bright chips that break off the cut into the picture. */
        private void splinters(float age, int way, int seed) {
            var random = new Random(seed * 7919L);
            for (int i = 0, count = 2 + FxSettings.pieces(8); i < count; i++) {
                float s = (random.nextFloat() - .5F) * .44F, wait = (s + .22F) * 2.2F, own = 3.2F + 2 * random.nextFloat(), k = (age - wait) / own, reach = .05F + .09F * random.nextFloat(), lean = (.5F + random.nextFloat()) * way, thick = .0022F + .0028F * random.nextFloat(); if (k <= 0 || k >= 1) { continue; }
                float from = reach * out(Math.max(0, k - .28F)), to = reach * out(k), x0 = way * s + lean * from, x1 = way * s + lean * to, y = .078F + above + s * s * .55F, middle = Mth.lerp(.65F, x0, x1), level = y + Mth.lerp(.65F, from, to);
                quad(x0, y + from, middle - thick, level + thick * lean, x1, y + to, middle + thick, level - thick * lean, k < .35F ? PALE : CORE, 0, 1 - k, 1 - k, 1 - k);
            }
        }
        private static float out(float t) { t = 1 - Mth.clamp(t, 0, 1); return 1 - t * t * t; }
        private static float ease(float t) { t = Mth.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
        /** The interface leaves out whatever is wound the other way, so that is turned round. */
        private void quad(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int color, float a, float b, float c, float d) {
            if ((cx - ax) * (dy - by) - (cy - ay) * (dx - bx) < 0) { point(dx, dy, color, d); point(cx, cy, color, c); point(bx, by, color, b); point(ax, ay, color, a); }
            else { point(ax, ay, color, a); point(bx, by, color, b); point(cx, cy, color, c); point(dx, dy, color, d); }
        }
        private void point(float t, float n, int color, float alpha) { out.vertex(matrix, x + (tx * t + nx * n) * unit, y + (ty * t + ny * n) * unit, 0).color(Math.round(Mth.clamp(alpha, 0, 1) * 255) << 24 | color).endVertex(); }
    }
    private HurtEdge() {}
}
