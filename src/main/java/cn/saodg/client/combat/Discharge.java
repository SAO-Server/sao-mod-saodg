package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * The moment a cast goes off: for one tick the zone is nothing but black and white, a column of light stands where the orb came
 * down, and a cage of thick bolts climbs the edge around everyone who is in it. All of it is solid, so it reads on snow at noon as
 * well as at night, and it goes by getting thinner, never paler. Drawn with vanilla geometry at every quality and under every shader pack.
 */
final class Discharge {
    static final float LIFE = 5.2F;
    private static final double COLUMN = 3, CAGE = 2.5;
    /** Everything starts this far below the floor, so that the floor and not a straight cut ends it. */
    private static final double ROOT = .15;
    private static final Vector3f DEEP = new Vector3f(.02F, .11F, .40F), CYAN = new Vector3f(.22F, .80F, 1), WHITE = new Vector3f(1, 1, 1), BLACK = new Vector3f(.01F, .01F, .02F);
    /** Draws solid shapes. {@code bright} is how far past white they go while light is collected. */
    interface Batch { void draw(float bright, Consumer<BufferBuilder> shapes); }
    /** One jagged line. @param turn the way across it at each of its corners */
    private record Line(Vec3[] at, double[] width, Vec3[] turn) {}
    /** Plain white would come out of the tone curve as a light grey, and only what is brighter throws a halo. */
    private static final float BURNING = 2.6F;
    private BufferBuilder out;
    private List<Line> lines = new ArrayList<>();
    private final Matrix4f matrix;
    private final Vec3 camera, origin;
    private final CombatCue cue;
    private final float age;
    private final int beat;
    /** The one tick without colour. Not for anyone who has asked for no flashes. */
    private final boolean stark;

    Discharge(Matrix4f matrix, Vec3 camera, CombatCue cue, int clock, float partial) {
        this.matrix = matrix; this.camera = camera; this.cue = cue; age = cue.age(clock, partial); beat = (int) age; origin = cue.effect.origin().subtract(camera); stark = age < 1 && FxSettings.flash() > .5F;
    }
    static boolean shown(CombatCue cue, int clock, float partial) { return cue.mode == CombatCue.Mode.IMPACT && cue.interruptible() && cue.age(clock, partial) < LIFE; }

    /** What stands behind the column, the column with everything torn off it, what stands in front of it. Each of the three is one body of light. */
    void paint(Batch batch) {
        if (stark) { batch.draw(1, buffer -> { out = buffer; floor(); }); }
        // Nearest last: solid shapes that do not know of each other.
        var points = cue.rim(); int bolts = 6 + FxSettings.pieces(8); var random = new Random(cue.seed * 31L + 808); var feet = new Vec3[bolts];
        for (int i = 0; i < bolts; i++) { var at = points.get(Math.floorMod((int) ((i + .6 * random.nextDouble()) * points.size() / bolts), points.size())); feet[i] = standing(cue.effect.point(at[0] - at[2] * .12, at[1] - at[3] * .12)); }
        double middle = origin.lengthSqr(); var order = IntStream.range(0, bolts).boxed().sorted(Comparator.comparingDouble(i -> -feet[i].lengthSqr())).toList(); boolean column = false;
        for (int i : order) { if (!column && feet[i].lengthSqr() < middle) { flush(batch); column(); flush(batch); column = true; } bolt(feet[i], i); } flush(batch); if (!column) { column(); flush(batch); }
    }
    private Vec3 standing(Vec3 flat) { return flat.add(0, cue.ground.height(flat.x - cue.effect.origin().x, flat.z - cue.effect.origin().z) + .02, 0).subtract(camera); }
    private void floor() {
        var drape = new Drape(out, matrix, camera, cue); double extent = cue.effect.zone().extent(); int steps = 32; drape.tint(BLACK, 1);
        for (int i = 0; i < steps; i++) { double a = i * Math.PI * 2 / steps, b = (i + 1) * Math.PI * 2 / steps; drape.quad(0, 0, .94, 0, 0, .94, Math.sin(a) * extent, Math.cos(a) * extent, .94, Math.sin(b) * extent, Math.cos(b) * extent, .94); }
        drape.tint(WHITE, 1); for (var wall : cue.walls()) { double wide = .055 * (1 - .55 * wall.sweep()); CombatEffectsRenderer.strip(drape, new ZoneShapes.Crack(wall.side(), wall.along(), wall.toSide(), wall.toAlong(), wide, wide, 0), 1); }
        for (int i = 0; i < steps; i++) { double a = i * Math.PI * 2 / steps, b = (i + 1) * Math.PI * 2 / steps, in = extent - .10; drape.quad(Math.sin(a) * in, Math.cos(a) * in, 1, Math.sin(b) * in, Math.cos(b) * in, 1, Math.sin(b) * extent, Math.cos(b) * extent, 1, Math.sin(a) * extent, Math.cos(a) * extent, 1); }
    }
    private static double out(double t) { t = 1 - Mth.clamp(t, 0, 1); return 1 - t * t * t; }

    /** Three blocks of light, split and torn along its sides. It narrows for whoever stands in it, or they would see nothing else. */
    private void column() {
        double near = Mth.clamp((Math.hypot(origin.x, origin.z) - .6) / 1.2, 0, 1), left = Math.pow(Mth.clamp(1 - (age - 1.6) / 2.6, 0, 1), 1.3), wide = .46 * near * left, high = COLUMN * out((age + .7) / 1.4); if (wide < .01) { return; }
        var random = new Random(cue.seed * 31L + 911 + beat * 77); int parts = 9; var at = new Vec3[parts + 1]; var width = new double[parts + 1]; var foot = standing(cue.effect.origin()); var side = LightBrush.level(foot);
        for (int i = 0; i <= parts; i++) { double share = i / (double) parts; at[i] = foot.add(side.scale((random.nextDouble() - .5) * .62 * wide * (i == 0 ? 0 : 1))).add(0, i == 0 ? -ROOT : high * share, 0); width[i] = wide * (i == 0 ? 1.9 : share > .99 ? .04 : (1 - .45 * share) * (.50 + .75 * random.nextDouble())); }
        line(at, width);
        // Two forks torn off it. They begin inside it, where its white covers their cut end.
        for (int fork = -1; fork <= 1; fork += 2) {
            int root = 2 + random.nextInt(3); var end = at[root].add(side.scale(fork * (.7 + .5 * random.nextDouble()) * near)).add(0, .5 + .6 * random.nextDouble(), 0); var bend = at[root].lerp(end, .5).add(side.scale(fork * .12)).add(0, -.10, 0);
            line(new Vec3[] {at[root], bend, end}, new double[] {.16 * left * near, .10 * left * near, .01});
        }
    }
    private void bolt(Vec3 foot, int index) {
        var random = new Random(cue.seed * 31L + 1201 + index * 53L + beat * 389L); double tall = CAGE * (.72 + .5 * new Random(cue.seed + index * 71L).nextDouble()) * out((age + .25) / 2), left = Mth.clamp(1 - (age - 3) / 2.2, 0, 1), wide = .085 * Math.pow(left, .8); if (wide < .004) { return; }
        int parts = 8; var at = new Vec3[parts + 1]; var width = new double[parts + 1]; var in = new Vec3(origin.x - foot.x, 0, origin.z - foot.z).normalize(); var along = new Vec3(-in.z, 0, in.x);
        for (int i = 0; i <= parts; i++) { double share = i / (double) parts, jag = i == 0 ? 0 : .36; at[i] = foot.add(0, i == 0 ? -ROOT : tall * share, 0).add(in.scale(.42 * share * share + (random.nextDouble() - .5) * jag * .6)).add(along.scale((random.nextDouble() - .5) * jag * 1.4)); width[i] = wide * (i == 0 ? 1.6 : (1 - .80 * share) * (.70 + .55 * random.nextDouble())); }
        line(at, width);
    }
    private void line(Vec3[] at, double[] width) { var turn = LightBrush.across(at); if (turn != null) { lines.add(new Line(at, width, turn)); } }
    /**
     * Three solid layers, dark outside so that they stand out against a bright sky, white inside. Everything torn off one body gets the
     * same layer before any of it gets the next, so that a fork grows out of the trunk instead of lying on it like cut paper.
     */
    private void flush(Batch batch) {
        var now = lines; lines = new ArrayList<>(); if (now.isEmpty()) { return; }
        for (int layer = 0; layer < 3; layer++) { int which = layer; batch.draw(!stark && layer == 2 ? BURNING : 1, buffer -> { out = buffer; for (var line : now) { layer(line, which); } }); }
    }
    /** Both pieces at a bend share the edge between them, so that the line has corners and no gaps. */
    private void layer(Line line, int layer) {
        var at = line.at(); var width = line.width(); var turn = line.turn(); var color = stark ? layer == 1 ? BLACK : WHITE : layer == 0 ? DEEP : layer == 1 ? CYAN : WHITE; double more = layer == 2 ? stark ? .18 : .62 : 1, rim = layer == 0 ? stark ? .030 : .017 : 0;
        for (int i = 0; i + 1 < at.length; i++) {
            var a = turn[i].scale(width[i] * more + rim); var b = turn[i + 1].scale(width[i + 1] * more + (i + 2 == at.length ? 0 : rim));
            corner(at[i].subtract(a), color); corner(at[i].add(a), color); corner(at[i + 1].add(b), color); corner(at[i + 1].subtract(b), color);
        }
    }
    private void corner(Vec3 at, Vector3f color) { out.vertex(matrix, (float) at.x, (float) at.y, (float) at.z).color(color.x, color.y, color.z, 1F).endVertex(); }
}
