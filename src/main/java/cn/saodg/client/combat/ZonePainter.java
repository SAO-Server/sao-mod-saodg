package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.List;

/**
 * The same cues as combat_zone.fsh, built from vertex-coloured quads. Used while a shader pack draws the world, where a
 * mod's own shader has no output, and whenever that shader is missing. Edges come from {@link AttackZone}, so both
 * variants end exactly where the hit does. Alpha is ordinary transparency here, not premultiplied light.
 */
final class ZonePainter {
    static final double CELL = .62;
    private static final Vector3f CREAM = new Vector3f(1, .93F, .80F), INK = new Vector3f(.03F, .02F, .03F), STONE = new Vector3f(.34F, .33F, .36F);
    private final Drape floor;
    private final CombatCue cue;
    private final AttackZone zone;
    private final double extent, reach;
    private final CombatPalette colors;
    private final float progress, opacity, seconds, flash, age;

    private ZonePainter(Drape floor, CombatCue cue, int clock, float partial, float seconds) {
        this.floor = floor; this.cue = cue; this.seconds = seconds; zone = cue.effect.zone(); extent = zone.extent(); colors = CombatPalette.floor(cue);
        progress = CombatEffectsRenderer.progress(cue, clock, partial); opacity = cue.opacity(clock, partial); age = cue.age(clock, partial); flash = FxSettings.flash();
        // How far edge light may fall inwards before it would cross the middle of a narrow zone.
        reach = Math.min(.9, zone.shape() == AttackZone.Shape.LANE ? Math.min(zone.width(), extent / 2) * .8 : extent * .4);
    }
    static void paint(Drape floor, CombatCue cue, int clock, float partial, float seconds) {
        var painter = new ZonePainter(floor, cue, clock, partial, seconds);
        switch (cue.mode) {
            case WINDUP, FADE -> painter.windup(); case IMPACT -> painter.impact(); case DASH -> painter.dash();
            case BREAK -> painter.shatter(); case ARRIVAL -> painter.arrival(); case SHOCKWAVE -> painter.shockwave(); case BLOCK -> {}
        }
    }
    /**
     * The edge once more, over the light that stands on it: a dark line and the bright one beside it. Added light eats any line below it,
     * and on sand and snow the edge of a zone was then only a brighter patch of a bright floor.
     */
    static void contour(Drape floor, CombatCue cue, int clock, float partial) {
        var painter = new ZonePainter(floor, cue, clock, partial, 0); float rise = painter.progress * painter.progress;
        switch (cue.mode) {
            case WINDUP -> { floor.tint(INK, painter.opacity); painter.edge(-.012, .062, .92, .92); painter.edge(-.115, -.088, .55, .55); floor.tint(mix(mix(painter.colors.tint(), painter.colors.hot(), rise), CREAM, .48F + .25F * rise), painter.opacity); painter.edge(-.088, -.012, .95, .95); }
            case IMPACT -> { float hot = CombatCue.alight(painter.age), left = hot * hot; if (left > .02F) { floor.tint(INK, left); painter.edge(-.012, .075, .92, .92); floor.tint(mix(painter.colors.blast(), CREAM, .45F), left); painter.edge(-.10, -.012, .95, .95); } }
            case DASH -> { double at = Math.min(1, painter.progress) * painter.extent, w = painter.zone.width(); if (at < painter.extent) { floor.tint(INK, painter.opacity); for (int side = -1; side <= 1; side += 2) { floor.quad(side * (w - .012), at, .9, side * (w - .012), painter.extent, .9, side * (w + .062), painter.extent, .9, side * (w + .062), at, .9); } } }
            default -> {}
        }
    }
    private static Vector3f mix(Vector3f from, Vector3f to, float amount) { return new Vector3f(from).lerp(to, Mth.clamp(amount, 0, 1)); }

    private void windup() {
        float rise = progress * progress; var color = mix(colors.tint(), colors.hot(), rise); boolean cells = cue.interruptible();
        outline(1);
        // Keep the cone translucent like combat_zone.fsh. Restore full strength for the rim and sign.
        boolean shield = cue.effect.answer() == CombatEffect.Answer.BLOCK && zone.shape() == AttackZone.Shape.CONE;
        floor.tint(color, shield ? opacity * (.45F + .23F * flash) : opacity);
        fill(0, 1, .17 + .16 * rise, .17 + .16 * rise); fill(0, progress, .22 + .08 * rise, .28 + .08 * rise);
        if (cells) { lattice(color, progress, opacity); }
        else if (zone.shape() == AttackZone.Shape.LANE) { chevrons(0); }
        else {
            double gap = 1 / (1.1 * extent), shift = seconds * 1.2 % 1 * gap;
            for (double at = shift - gap; at < 1; at += gap) { stripe(at, gap * .27, at < progress ? .28 : .13); }
        }
        if (shield) { floor.tint(color, opacity); }
        edge(-reach, 0, 0, .34 + .1 * rise); edge(0, .36, .24 + .18 * rise, 0);
        front(color, .55);
        floor.tint(mix(color, CREAM, .48F + .25F * rise), opacity); edge(-.09, -.01, 1, 1);
        // The last ticks have to be seen coming: the edge grows broad towards the blow.
        float due = Math.max(0, Math.min(1, (progress - .82F) / .18F)); if (due > 0) { edge(-.27, -.09, .25 * due * due, .70 * due * due); }
        if (cue.effect.answer() == CombatEffect.Answer.DODGE) { tape(color, 0); }
        sign(color, rise, 0);
    }
    /** Stripes along the inside of the edge: this one has to be left. */
    private void tape(Vector3f color, double from) {
        var points = zone.outline(.34); int size = points.size();
        for (int i = 0; i < size; i++) {
            var a = points.get(i); var b = points.get((i + 1) % size); double ax = -a[0], ay = extent / 2 - a[1], far = Math.max(.01, Math.hypot(ax, ay)), bx = -b[0], by = extent / 2 - b[1], next = Math.max(.01, Math.hypot(bx, by));
            if (Math.min(a[1], b[1]) < from) { continue; }
            floor.tint(i % 2 == 0 ? mix(color, CREAM, .35F) : INK, opacity); double alpha = i % 2 == 0 ? .85 : .55, depth = Math.min(.5, zone.width() * .4);
            floor.quad(a[0], a[1], alpha, b[0], b[1], alpha, b[0] + bx / next * depth, b[1] + by / next * depth, alpha, a[0] + ax / far * depth, a[1] + ay / far * depth, alpha);
        }
    }
    /** The same signs as in the shader, dark underneath so they stand out on any floor. */
    private void sign(Vector3f color, float rise, double from) {
        float visible = CombatEffectsRenderer.floorSymbol(cue);
        if (visible < .01F) { return; }
        var mark = CombatEffectsRenderer.mark(cue); double[] glyph = mark.glyph();
        boolean leave = mark.answer() == CombatEffect.Answer.DODGE; double gap = mark.size() * WarningMark.GAP; int rows = leave ? (int) Math.max(1, Math.floor(extent / gap)) : 1; double start = leave ? (extent - rows * gap) / 2 + gap / 2 : 0;
        boolean shield = mark.answer() == CombatEffect.Answer.BLOCK && zone.shape() == AttackZone.Shape.CONE;
        for (int layer = 0; layer < 2; layer++) {
            if (layer == 0) { floor.tint(INK, opacity); } else { floor.tint(mix(color, new Vector3f(1, 1, 1), .55F + .2F * rise), opacity); }
            double grow = layer == 0 ? 1.16 : 1;
            double alpha = (layer == 0 ? (shield ? .92 : .55) : .95) * visible;
            for (int row = 0; row < rows; row++) { for (int side = leave ? -1 : 1; side <= 1; side += 2) { for (int i = 0; i < glyph.length; i += 8) {
                double[][] at = new double[4][];
                for (int k = 0; k < 4; k++) {
                    double x = glyph[i + k * 2];
                    if (shield && layer == 0 && Math.abs(x) < .1) { x = 0; }
                    at[k] = mark.place(x * grow, glyph[i + k * 2 + 1] * grow);
                }
                double move = start + row * gap; if (move < from) { continue; } floor.quad(at[0][0] * side, at[0][1] + move, alpha, at[1][0] * side, at[1][1] + move, alpha, at[2][0] * side, at[2][1] + move, alpha, at[3][0] * side, at[3][1] + move, alpha);
            } } }
        }
    }
    private void front(Vector3f color, double strength) {
        if (progress <= .01) { return; }
        double soft = .24 / extent, core = .035 / extent;
        floor.tint(color, opacity); fill(Math.max(0, progress - soft), progress, 0, strength); fill(progress, Math.min(1, progress + soft * .5), strength, 0);
        floor.tint(mix(color, CREAM, .6F), opacity); fill(Math.max(0, progress - core), Math.min(1, progress + core), .85, .85);
    }
    /** Two ticks of light over the whole zone, then every colour of the warning is gone: a zone that kept its edge or its cracks alight would look like the next blow. */
    private void impact() {
        float hot = CombatCue.alight(age); if (hot <= 0) { return; }
        float left = (1 - progress) * hot, burst = left * left * left, full = hot * (1 - Mth.clamp(age / 2.6F, 0, 1)), seams = hot; var color = new Vector3f(colors.blast()).mul(cue.floorLight(age));
        double travel = (1 - (1 - progress) * (1 - progress)) * Math.min(1.35, extent * .25);
        outline(burst * .8F);
        floor.tint(color, 1); fill(0, 1, .45 * full, .30 * full);
        floor.tint(mix(color, CREAM, .7F), burst * flash); fill(0, .30, .75, 0);
        if (seams > 0) {
            double wide = .8 + 2.2 * Math.exp(-age * 1.1); floor.tint(color, seams * .85F); for (var crack : cue.cracks()) { CombatEffectsRenderer.strip(floor, crack, wide); }
            floor.tint(mix(color, CREAM, .7F), burst); for (var crack : cue.cracks()) { CombatEffectsRenderer.strip(floor, crack, wide * .35); }
        }
        if (cue.interruptible()) { lattice(color, 0, full); }
        floor.tint(color, left); edge(travel - .34, travel, 0, .7); edge(travel, travel + .16, .7, 0);
        floor.tint(mix(color, CREAM, .4F * burst + .25F), left); ragged(-.1, 0, .9, age * .05);
    }
    /**
     * What shows how wide the blow was once its light is gone: the floor lies in loose plates over the whole zone, some in their
     * own shadow, some leaning to the sky, all of them darker than a warning. {@code open} is how far it has broken up already.
     */
    static void broken(Drape floor, CombatCue cue, float open, float left) {
        var zone = cue.effect.zone(); double extent = zone.extent(); boolean lane = zone.shape() == AttackZone.Shape.LANE; double half = zone.shape() == AttackZone.Shape.CIRCLE ? Math.PI : zone.width(), area = lane ? 2 * half * extent : half * extent * extent; int plates = Mth.clamp((int) Math.round(area / .62), 8, 190);
        for (int i = 0; i < plates; i++) {
            // Spread evenly, but along no line and no circle: broken stone knows no pattern.
            double far = (i + .5) / plates, across = 2 * ((i * .6180340 + luck(cue, 1, 9)) % 1) - 1, own = luck(cue, i, 2), size = .30 + .30 * luck(cue, i, 3) * luck(cue, i, 4); far = lane ? far * extent : Math.sqrt(far) * extent; far += (luck(cue, i, 5) - .5) * .5;
            double side = lane ? across * half : Math.sin(across * half) * far, along = lane ? far : Math.cos(across * half) * far; if (far / extent > open || zone.distance(side, along) > -size * .75) { continue; }
            double whole = Mth.clamp((left * 1.5 - .45 + .5 * own) * 1.8, 0, 1); if (whole <= 0) { continue; }
            boolean sky = own > .66; floor.tint(sky ? STONE : INK, 1); double alpha = whole * (sky ? .30 : .30 + .34 * luck(cue, i, 6)), turn = luck(cue, i, 7) * Math.PI * 2; double[][] corner = new double[5][];
            for (int k = 0; k < 5; k++) { double at = turn + (k + .7 * (luck(cue, i * 5 + k, 8) - .5)) * Math.PI * 2 / 5, out = size * (.62 + .60 * luck(cue, i * 5 + k, 10)); corner[k] = new double[] {side + Math.sin(at) * out, along + Math.cos(at) * out}; }
            floor.quad(corner[0][0], corner[0][1], alpha, corner[1][0], corner[1][1], alpha, corner[2][0], corner[2][1], alpha, corner[3][0], corner[3][1], alpha); floor.quad(corner[0][0], corner[0][1], alpha, corner[3][0], corner[3][1], alpha, corner[4][0], corner[4][1], alpha, corner[4][0], corner[4][1], alpha);
        }
    }
    private static double luck(CombatCue cue, int at, int salt) { return Math.floorMod(Mth.murmurHash3Mixer(cue.seed * 31 + at * 7919 + salt * 104729), 1000) / 1000.0; }
    private void dash() {
        // Ahead of the body the lane still hurts and stays exactly as it was warned of; behind it there is only broken floor.
        double w = zone.width(), now = Math.min(1, progress), at = now * extent; var color = colors.hot();
        floor.tint(color, opacity); if (now < 1) { fill(now, 1, .50, .56); chevrons(at); }
        floor.tint(colors.blast(), opacity); fill(Math.max(0, now - 1.6 / extent), now, 0, .7);
        front(colors.blast(), .8); if (now >= 1) { return; }
        tape(color, at); sign(color, 1, at);
        for (int side = -1; side <= 1; side += 2) {
            floor.tint(INK, opacity); floor.quad(side * (w - .02), at, .8, side * (w - .02), extent, .8, side * (w + .11), extent, .8, side * (w + .11), at, .8);
            floor.tint(mix(colors.blast(), CREAM, .3F), opacity); floor.quad(side * (w - .09), at, .8, side * (w - .09), extent, .8, side * (w - .01), extent, .8, side * (w - .01), at, .8);
        }
        fill(1 - .09 / extent, 1, .8, .8);
    }
    /** The zone comes apart cell by cell. */
    private void shatter() {
        outline((1 - progress) * .75F);
        for (var cell : cue.cells()) {
            float left = cell.noise() * .75F + .25F - progress * 1.05F; if (left <= 0) { continue; }
            float dying = 1 - Mth.clamp(left / .22F, 0, 1); double size = CELL / 2 * (1 - .25 * dying);
            double fill = .20 + .15 * dying * flash;
            floor.tint(mix(colors.hot(), colors.tint(), progress * 4), Math.min(1, left * 25));
            hexagon(cell.side(), cell.along(), 0, size, fill, fill);
            floor.tint(colors.hot(), Math.min(1, left * 25)); hexagon(cell.side(), cell.along(), size * .87, size, .48, .48);
        }
        floor.tint(colors.tint(), 1 - progress); edge(-.09, -.01, .5, .5);
    }
    private void arrival() {
        double open = 1 - Math.pow(1 - Math.min(progress * 2.4, 1), 3), fade = 1 - Mth.smoothstep(Mth.clamp((progress - .45F) / .55F, 0, 1));
        if (cue.calm()) { floor.tint(colors.tint(), (float) fade); hairline(.94 * open); dial(6, .6, .60 * open, .60 * open + .05 / extent, -seconds * .5, .6); return; }
        floor.tint(INK, (float) fade); fill(.94 * open, 1.06 * open, .45, 0);
        floor.tint(colors.tint(), (float) fade); fill(0, .92 * open, .5, .2); fill(.70 * open, .92 * open, 0, .3);
        floor.tint(mix(colors.tint(), new Vector3f(1, 1, 1), .25F), (float) fade); fill(.89 * open, .95 * open, .95, .95); fill(.645 * open, .675 * open, .7, .7);
        dial(12, .38, .735 * open, .845 * open, seconds * .35, .8); dial(6, .5, .47 * open, .53 * open, -seconds * .5, .65);
    }
    /** A front that runs outward. A boss' defeat is thin and unfilled so it can never be read as another slam. */
    private void shockwave() {
        if (cue.calm()) { float rest = 1 - progress; double out = 1 - rest * rest * rest; floor.tint(colors.tint(), (float) Math.sqrt(rest)); hairline(out); floor.tint(colors.tint(), rest * .6F); hairline(out * .8); return; }
        float left = 1 - progress, at = 1 - left * left * left; boolean victory = cue.victory(); double tail = (victory ? .8 : 2.2) / extent, tip = .22 / extent, end = 1 - Mth.clamp((at - .96F) / .04F, 0, 1);
        floor.tint(colors.tint(), (float) (left * end)); fill(Math.max(0, at - tail), at, 0, victory ? .45 : .6); fill(at, Math.min(1, at + tip), .8, 0);
        floor.tint(mix(colors.tint(), new Vector3f(1, 1, 1), .6F), (float) (left * end)); fill(Math.max(0, at - .09 / extent), at, .95, .95);
        if (victory) { double second = at * .72; floor.tint(colors.hot(), left * .7F); fill(Math.max(0, second - .05 / extent), second + .05 / extent, .8, .8); }
    }

    /** Thread of light at one distance. Whatever hurts nobody is drawn with it, so it never looks like a zone. */
    private void hairline(double at) { double half = .035 / extent; fill(Math.max(0, at - half), at, 0, .8); fill(at, Math.min(1, at + half), .8, 0); }
    /** Dark line and shade just outside the edge. Light alone disappears on sand, snow and quartz. */
    private void outline(float strength) { floor.tint(INK, strength * opacity); edge(-.02, .11, .86, .86); edge(.11, .42, .38, 0); edge(-reach * .5, -.085, 0, .18); }

    /** Fills between two distances of the sweep: 0 at the attacker or centre, 1 at the far edge. */
    private void fill(double from, double to, double fromAlpha, double toAlpha) {
        if (to <= from) { return; }
        if (zone.shape() == AttackZone.Shape.LANE) { double w = zone.width(); floor.quad(-w, from * extent, fromAlpha, w, from * extent, fromAlpha, w, to * extent, toAlpha, -w, to * extent, toAlpha); return; }
        double half = zone.shape() == AttackZone.Shape.CONE ? zone.width() : Math.PI; int steps = Math.max(8, (int) Math.ceil(2 * half * extent / .5));
        for (int i = 0; i < steps; i++) { slice(half * (2.0 * i / steps - 1), half * (2.0 * (i + 1) / steps - 1), from * extent, to * extent, fromAlpha, toAlpha); }
    }
    private void slice(double a, double b, double near, double far, double nearAlpha, double farAlpha) {
        double as = Math.sin(a), ac = Math.cos(a), bs = Math.sin(b), bc = Math.cos(b);
        floor.quad(as * near, ac * near, nearAlpha, bs * near, bc * near, nearAlpha, bs * far, bc * far, farAlpha, as * far, ac * far, farAlpha);
    }
    private void stripe(double at, double half, double alpha) { fill(Mth.clamp(at - half, 0, 1), Mth.clamp(at, 0, 1), 0, alpha); fill(Mth.clamp(at, 0, 1), Mth.clamp(at + half, 0, 1), alpha, 0); }
    private void dial(int count, double share, double near, double far, double turn, double alpha) {
        double step = Math.PI * 2 / count; int pieces = Math.max(1, (int) Math.ceil(step * share * far * extent / .4));
        for (int i = 0; i < count; i++) { for (int j = 0; j < pieces; j++) { double from = (i + turn) * step; slice(from + step * share * j / pieces, from + step * share * (j + 1) / pieces, near * extent, far * extent, alpha, alpha); } }
    }
    /** Arrows that point the way the attack travels. */
    private void chevrons(double passed) {
        double w = zone.width() * .72, bar = .26, gap = .95, drop = w * .7;
        for (double tip = seconds * 1.45 % gap; tip < extent + drop; tip += gap) {
            if (tip - bar < passed) { continue; } double alpha = passed > 0 || tip / extent < progress ? .55 : .28;
            for (int side = -1; side <= 1; side += 2) {
                double near = Math.min(tip, extent), far = tip - drop; if (tip - bar >= extent || far <= passed) { continue; }
                floor.quad(0, near, alpha, side * w, Math.max(0, far), alpha * .5, side * w, Math.max(0, far - bar), 0, 0, Math.max(0, tip - bar), 0);
            }
        }
    }
    /** Cell walls mark an attack that a hit can stop, so the pattern says so without its colour. */
    private void lattice(Vector3f color, float lit, float strength) {
        double half = .026; var bright = mix(color, new Vector3f(1, 1, 1), .38F);
        for (var wall : cue.walls()) {
            double alpha = wall.sweep() < lit ? .95 : .55, dx = wall.toSide() - wall.side(), dz = wall.toAlong() - wall.along(), length = Math.hypot(dx, dz), nx = -dz / length * half, nz = dx / length * half;
            floor.tint(bright, strength); floor.quad(wall.side() - nx, wall.along() - nz, alpha, wall.toSide() - nx, wall.toAlong() - nz, alpha, wall.toSide() + nx, wall.toAlong() + nz, alpha, wall.side() + nx, wall.along() + nz, alpha);
        }
    }
    private void hexagon(double side, double along, double near, double far, double nearAlpha, double farAlpha) {
        double scale = 1 / Math.cos(Math.PI / 6);
        for (int i = 0; i < 6; i++) {
            double a = (i + .5) * Math.PI / 3, b = a + Math.PI / 3, as = Math.cos(a) * scale, ac = Math.sin(a) * scale, bs = Math.cos(b) * scale, bc = Math.sin(b) * scale;
            floor.quad(side + as * near, along + ac * near, nearAlpha, side + bs * near, along + bc * near, nearAlpha, side + bs * far, along + bc * far, farAlpha, side + as * far, along + ac * far, farAlpha);
        }
    }
    /** A band that follows the edge, between two distances from it; negative is inside. */
    private void edge(double from, double to, double fromAlpha, double toAlpha) {
        List<double[]> points = cue.rim(); int size = points.size();
        for (int i = 0; i < size; i++) {
            var a = points.get(i); var b = points.get((i + 1) % size);
            floor.quad(a[0] + a[2] * from, a[1] + a[3] * from, fromAlpha, b[0] + b[2] * from, b[1] + b[3] * from, fromAlpha, b[0] + b[2] * to, b[1] + b[3] * to, toAlpha, a[0] + a[2] * to, a[1] + a[3] * to, toAlpha);
        }
    }
    /** The same band with pieces missing, more of them the more it is worn. It never leaves its place. */
    private void ragged(double from, double to, double alpha, double worn) {
        List<double[]> points = cue.rim(); int size = points.size();
        for (int i = 0; i < size; i++) {
            var a = points.get(i); var b = points.get((i + 1) % size); double near = alpha * whole(i, worn), far = alpha * whole((i + 1) % size, worn); if (near + far <= 0) { continue; }
            floor.quad(a[0] + a[2] * from, a[1] + a[3] * from, near, b[0] + b[2] * from, b[1] + b[3] * from, far, b[0] + b[2] * to, b[1] + b[3] * to, far, a[0] + a[2] * to, a[1] + a[3] * to, near);
        }
    }
    private double whole(int point, double worn) { return Mth.clamp((Math.floorMod(Mth.murmurHash3Mixer(cue.seed * 31 + point), 1000) / 1000.0 - worn) * 4, 0, 1); }
}
