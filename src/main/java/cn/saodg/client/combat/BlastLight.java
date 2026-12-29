package cn.saodg.client.combat;

import cn.saodg.client.GlowPass;
import cn.saodg.client.LightBrush;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Everything a cue raises above the floor: slashes, thrusts, bursts, sparks, crystal shards, beams. All of it is a function
 * of the cue's age. Attacks arrive within three ticks, hold for a moment and then come apart unevenly.
 */
public final class BlastLight {
    private static final Vector3f WHITE = new Vector3f(1, 1, 1), PALE = new Vector3f(1, .95F, .84F), SPARK = new Vector3f(1, .72F, .34F), WIND = new Vector3f(.86F, .92F, 1);
    /** What a jet of glowing dirt turns into as it climbs. */
    private static final Vector3f DIRT = new Vector3f(.42F, .20F, .08F);
    /** Outline of a hard shape. */
    private static final Vector3f CHAR = new Vector3f(.13F, .06F, .02F);
    /** Direction the light on solid shards comes from. */
    private static final Vec3 SUN = new Vec3(.42, .82, .38).normalize();
    private final LightBrush brush;
    private final Minecraft client;
    private final Vec3 camera, origin;
    private final CombatCue cue;
    private final CombatEffect effect;
    private final AttackZone zone;
    private final CombatPalette colors;
    private final double extent;
    private final float time, partial, age, progress, opacity, flash;

    private BlastLight(LightBrush brush, Minecraft client, Vec3 camera, CombatCue cue, int clock, float partial) {
        this.brush = brush; this.client = client; this.camera = camera; this.cue = cue; this.partial = partial; effect = cue.effect; zone = effect.zone(); extent = zone.extent(); colors = CombatPalette.of(cue);
        time = clock % 24000 + partial; age = cue.age(clock, partial); progress = Math.min(1, CombatEffectsRenderer.progress(cue, clock, partial)); opacity = cue.opacity(clock, partial); flash = FxSettings.flash(); origin = effect.origin().subtract(camera);
    }
    /** Only the light along the edge of a warning, for when it is drawn apart from everything that glows. */
    static void edge(LightBrush brush, Minecraft client, Vec3 camera, CombatCue cue, int clock, float partial) { new BlastLight(brush, client, camera, cue, clock, partial).edge(); }
    static void paint(LightBrush brush, Minecraft client, Vec3 camera, CombatCue cue, int clock, float partial) {
        var light = new BlastLight(brush, client, camera, cue, clock, partial);
        // The sweep crosses the grip in projection. Lay its solid bevel over the translucent sheet.
        boolean bladeLast = cue.wrist != null && cue.swept();
        if (cue.wrist != null && !bladeLast) { SweepBlade.paint(brush, cue, camera, light.age); }
        switch (cue.mode) {
            case WINDUP, FADE -> light.windup();
            case IMPACT -> { switch (light.zone.shape()) { case CONE -> light.slash(); case LANE -> light.thrust(); case CIRCLE -> { if (cue.interruptible()) { light.discharge(); } else { light.slam(); } } } for (var wound : cue.wounds) { light.wound(wound, clock); } }
            case DASH -> { light.dash(); for (var hit : cue.hits) { light.ram(hit, clock); } light.passed(clock); } case BREAK -> light.shatter(); case ARRIVAL -> light.arrival(); case SHOCKWAVE -> light.shockwave(); case BLOCK -> light.guard();
        }
        if (bladeLast) { SweepBlade.paint(brush, cue, camera, light.age); }
        cue.wrist = null;
    }
    /** Light a blow throws on everything around it: full for two ticks, then a faint warm rest that dies away with the cracks. */
    private double fading() { return (.80 + .20 * Math.exp(-age)) * CombatCue.alight(age) + .16 * Math.exp(-age * .16) * (1 - CombatCue.alight(age)); }
    private static double ease(double t) { t = 1 - Mth.clamp(t, 0, 1); return 1 - t * t * t; }
    private static double lazy(double t) { t = Mth.clamp(t, 0, 1); return t * t * (3 - 2 * t); }
    private static Vector3f mix(Vector3f from, Vector3f to, double amount) { return new Vector3f(from).lerp(to, (float) Mth.clamp(amount, 0, 1)); }
    private Vec3 point(double side, double along, double height) { return effect.point(side, along).subtract(camera).add(0, height, 0); }
    private Random random(int salt) { return new Random(cue.seed * 31L + salt); }

    private void edge() {
        // Put these over the completed floor decal. Bloom and the bright floor would swallow them in the earlier pass.
        if (cue.mode == CombatCue.Mode.WINDUP && client.options.getCameraType().isFirstPerson()) {
            var source = client.level.getEntity(effect.entity());
            if (source != null && source.isInvisible()) { GuardTell.floorBeat(brush, cue, camera, opacity, progress); }
        }
        // Ahead of a charge the edge keeps burning as it did in the last tick of the warning, behind it there is nothing left to warn of.
        if (cue.mode == CombatCue.Mode.DASH) { curtain(.62, colors.hot(), .62F * opacity, progress * extent); return; }
        float heat = progress * progress; curtain(.34 + .46 * heat, mix(colors.tint(), colors.hot(), heat), (.34F + .46F * heat) * opacity);
    }
    private void windup() {
        float heat = progress * progress; var color = mix(colors.tint(), colors.hot(), heat); if (!GlowPass.collecting()) { edge(); }
        var source = client.level.getEntity(effect.entity()); if (source == null) { return; }
        if (cue.mode == CombatCue.Mode.WINDUP && !source.isInvisible() && client.options.getCameraType().isFirstPerson()) {
            GuardTell.paint(brush, cue, camera, client.gameRenderer.getMainCamera(), opacity, progress);
        }
        if (cue.interruptible()) {
            // In the last three ticks both hands drag the light down out of the air and into the floor, where the blow comes out.
            var orb = CombatEffectsClient.orb(source, partial).subtract(camera); double fallen = cue.mode == CombatCue.Mode.WINDUP ? Mth.clamp(1 - (cue.length() - age) / 3, 0, 1) : 0; if (fallen <= 0) { gathering(orb, color); return; }
            var aim = origin.add(0, .12, 0); var feet = source.getPosition(partial).subtract(camera); var ahead = new Vec3(aim.x - feet.x, 0, aim.z - feet.z); ahead = ahead.lengthSqr() < .04 ? source.getViewVector(partial).multiply(1, 0, 1).normalize() : ahead.normalize(); var beside = new Vec3(-ahead.z, 0, ahead.x);
            var at = dragged(orb, feet, ahead, aim, fallen); GlowPass.light(at, 3.4, color, opacity); float power = .95F * opacity;
            // It leaves a torn trail, and two thick strands tie it to the hands that pull.
            brush.with(LightBrush.STREAK, cue.seed); for (int i = 0; i < 4; i++) { double from = Math.max(0, fallen - .12 * (4 - i)), to = Math.max(0, fallen - .12 * (3 - i)); if (to > from) { brush.streak(dragged(orb, feet, ahead, aim, from), dragged(orb, feet, ahead, aim, to), .05 + .06 * i, .11 + .06 * i, color, power * i / 4, power * (i + 1) / 4, i); } }
            var palms = palms(feet, ahead, fallen); for (int side = -1; side <= 1; side += 2) { var palm = palms.add(beside.scale(.30 * side)); brush.with(LightBrush.STREAK, cue.seed + side * 9).streak(palm, at, .035, .10, mix(color, WHITE, .35), power, power, 0); brush.streak(palm, at, .012, .035, WHITE, power, power, 3); }
            brush.with(LightBrush.ORB, cue.seed).disc(at, 1.2 - .55 * fallen * fallen, mix(color, WHITE, .5 * fallen), power);
        }
        else if (cue.mode == CombatCue.Mode.WINDUP && cue.wrist == null) {
            // One gleam just before the blow: the moment to act, readable without looking at the floor.
            float due = cue.length() - age, t = 1 - (due - 1.5F) / 6; if (t <= 0 || t >= 1) { return; }
            var at = source.getPosition(partial).add(0, source.getBbHeight() * 1.02, 0).subtract(camera); at = at.subtract(at.normalize().scale(.6)); float power = (float) Math.sin(Math.PI * Math.sqrt(t)) * (.35F + .65F * flash); double size = cue.boss() ? 1.9 : 1.15;
            brush.with(LightBrush.RAYS, cue.seed).rays(at, size * (.5 + .5 * power), colors.hot(), power * .9F);
            var side = LightBrush.level(at); var up = new Vec3(0, 1, 0);
            brush.with(LightBrush.STREAK, cue.seed); double wide = size * .85 * power;
            brush.streak(at, at.add(side.scale(wide)), .055, .002, PALE, power, 0, 0); brush.streak(at, at.add(side.scale(-wide)), .055, .002, PALE, power, 0, 3);
            brush.streak(at, at.add(up.scale(wide * .55)), .045, .002, PALE, power, 0, 5); brush.streak(at, at.add(up.scale(-wide * .55)), .045, .002, PALE, power, 0, 7);
        }
    }
    /** Where the hands of a casting body are while its arms come down, see AttackPose. */
    private static Vec3 palms(Vec3 feet, Vec3 ahead, double share) { double arm = Mth.lerp(lazy(share), 2.70, .95); return feet.add(0, 1.38 - Math.cos(arm) * .72, 0).add(ahead.scale(Math.sin(arm) * .72 + .12)); }
    /** The light goes with the hands at first and is flung out of them into the floor at the end. */
    private static Vec3 dragged(Vec3 orb, Vec3 feet, Vec3 ahead, Vec3 aim, double share) {
        var held = palms(feet, ahead, share).add(ahead.scale(.45)); var way = orb.lerp(held, lazy(share * 2.4)); double flung = Mth.clamp((share - .42) / .58, 0, 1); return way.lerp(aim, flung * flung);
    }
    /** A cast that can be stopped: a boiling core that feeds on strands of light pulled in from around it. */
    private void gathering(Vec3 at, Vector3f color) {
        brush.with(LightBrush.ORB, cue.seed).disc(at, .55 + .65 * progress, color, .95F * opacity); GlowPass.light(at, 2.2 + progress, color, (.35 + .55 * progress) * opacity);
        int strands = FxSettings.pieces(Math.round(7 + 9 * progress));
        for (int i = 0; i < strands && brush.room(); i++) {
            double beat = time * (.055 + .02 * (i % 3)) + i * .618, share = beat - Math.floor(beat); var random = new Random((long) Math.floor(beat) * 7919 + i * 131L + cue.seed);
            var from = new Vec3(random.nextGaussian(), random.nextGaussian() * .7, random.nextGaussian()).normalize(); double far = 1.9 * (1 - share * share), near = Math.max(.12, far - .55 * (.4 + share)); var curl = from.cross(new Vec3(0, 1, 0)).scale(.55 * share * (1 - share) * 2);
            float power = (float) Math.sin(Math.PI * share) * opacity;
            brush.with(LightBrush.STREAK, i * 17 + cue.seed).streak(at.add(from.scale(far)).add(curl), at.add(from.scale(near)).add(curl.scale(.8)), .008, .05, mix(color, WHITE, share * .5), power * .2F, power, i * 3);
        }
    }

    /** A swung blade: one torn crescent that whips across the cone and is eaten from its tail. */
    private void slash() {
        boolean boss = cue.boss(); double swept = zone.width() * (1 - 2 * SweepBlade.arc(age + SweepBlade.LEAD)); GlowPass.light(point(Math.sin(swept) * extent * .6, Math.cos(swept) * extent * .6, boss ? 1.5 : 1.1), extent * (boss ? 1.25 : 1.1) + 1, colors.blast(), (boss ? 1.35 : 1.05) * fading());
        crescent(-SweepBlade.LEAD, boss ? 1.55 : 1.12, SweepBlade.rise(boss, false), 1, boss ? 7 : 6, 1);
        if (boss && FxSettings.quality() > FxSettings.LIGHT) { crescent(.7F, .95, .55, .82, 4, .44F); }
        // The arc lies at the edge of the zone, behind whoever is hit. They see the weapon pass in front of them as well.
        if (cue.passing < 0) { double[] eyes = CombatEffectsClient.local(effect, camera); cue.passing = passing(zone, eyes[0], eyes[1]); }
        if (cue.passing > 0) {
            crescent(-SweepBlade.LEAD, boss ? 1.42 : 1.22, SweepBlade.rise(boss, true),
                    cue.passing / extent, boss ? 6.5F : 5.5F, cue.swept() ? .80F : .9F);
        }
        if (cue.paving != null && cue.paving.contact() >= 0) { scrape(cue.paving.contact()); }
        if (cue.cleave != null) {
            strikeStone();
            return;
        }
        if (age < 5) { ball(point(0, extent * .62, 1), extent * .22 * ease(age / 2), colors.blast(), flash * (float) Math.exp(-age * 1.2) * .48F); }
        for (int i = 0; i < 3; i++) {
            double angle = (i - 1) * zone.width() * .62; sparks(point(Math.sin(angle) * extent * .7, Math.cos(angle) * extent * .7, .5), effect.point(-Math.cos(angle), Math.sin(angle)).subtract(effect.origin()), 7, .42, .045, 11, SPARK, 40 + i, (2 - i) * .8F);
        }
    }
    /** The flare moves down the cut. No fixed orb between the defender and the attacking arm. */
    private void strikeStone() {
        var edge = cue.cleave.edge();
        for (int i = 2; i < edge.size() - 1; i += 2) {
            var p = edge.get(i);
            double since = age - p.tick();
            if (since <= 0 || since >= 16) { continue; }
            var at = p.contact(cue);
            if (at == null) { continue; }
            var floor = at.subtract(camera);
            var next = edge.get(i + 1);
            var way = effect.point(next.side(), next.along()).subtract(effect.point(p.side(), p.along())).normalize();
            sparks(floor.add(0, .09, 0), way.add(0, .32, 0), 8, .59, .051, 11, SPARK, 40 + i, (float) p.tick(), floor.y);
            if (since < 1.25 && floor.lengthSqr() > 1) {
                float heat = (float) ((1 - since / 1.25) * flash);
                ball(floor.add(0, .06, 0), .51 * ease(since * 4), colors.blast(), .32F * heat);
            }
        }
    }

    /** A brief fan of chips at the first riser, following the tangent of the cutting edge. */
    private void scrape(double contact) {
        double t = age + SweepBlade.LEAD - 2.6 * (1 - Math.cbrt(1 - contact));
        if (t <= 0 || t >= 4) { return; }
        double angle = zone.width() * 1.06 * (1 - 2 * contact);
        double radius = extent * .975;
        double height = SweepBlade.edgeHeight(true, 1.55, SweepBlade.rise(true, false), contact) + cue.paving.lift(contact);
        var at = point(Math.sin(angle) * radius, Math.cos(angle) * radius, height);
        if (at.lengthSqr() < 1) { return; }
        var tangent = effect.point(-Math.cos(angle), Math.sin(angle)).subtract(effect.origin());
        var random = random(301);
        brush.with(LightBrush.STREAK, cue.seed);
        for (int i = 0, count = FxSettings.pieces(9); i < count && brush.room(); i++) {
            double speed = .18 + .35 * random.nextDouble(), up = .24 + .35 * random.nextDouble();
            double span = .48 * (random.nextDouble() - .5);
            var way = tangent.scale(speed).add(-tangent.z * span, up, tangent.x * span);
            double tail = Math.max(0, t - .85);
            float power = (float) ((1 - t / 4) * (.6 + .4 * flash));
            brush.streak(at.add(way.scale(tail)).add(0, -.077 * tail * tail, 0),
                    at.add(way.scale(t)).add(0, -.077 * t * t, 0), .006, .042, SPARK, 0, power, i);
        }
    }
    /** How far from the attacker a swing crosses the view of someone at this place of its frame; 0 for everyone it does not reach. */
    static double passing(AttackZone zone, double side, double along) {
        double far = Math.hypot(side, along); return far < 1.3 || zone.distance(side, along) > .4 ? 0 : Mth.clamp(far - .95, .75, zone.extent() * .7);
    }
    private void crescent(float late, double height, double rise, double reach, float life, float strength) {
        float t = age - late; if (t <= 0 || t >= life) { return; }
        double half = zone.width() * 1.06, head = SweepBlade.arc(t), tail = Math.pow(Mth.clamp((t - 1.4) / (life - 1.4), 0, 1), .8) * .92; if (head - tail < .02) { return; }
        float power = (float) (strength * (1 - .85 * Math.pow(Mth.clamp((t - 2.2) / (life - 2.2), 0, 1), 1.5))); int steps = 34; double[] rows = {0, .06, .22, .55, 1};
        double outer = extent * reach * SweepBlade.outer(t); int seed = cue.seed + (int) (late * 10);
        boolean closeSweep = cue.swept() && reach < 1;
        // Keep the travelling edge visible with flash reduced, without a wall of light behind it.
        power *= .55F + .45F * flash;
        if (cue.swept()) {
            power *= (float) (1 - .33 * lazy((t - .7) / 1.8));
        } else if (cue.cleave != null) {
            power *= reach < 1 ? .86F : .74F;
        }
        if (cue.cleave != null) {
            power *= (float) (1 - lazy((t - 2.2) / 2.5));
            if (power < .005F) { return; }
        }
        double width = (LightBrush.detailed() ? .10 : .063) * (closeSweep ? .75 : 1);
        for (int i = 0; i < steps; i++) {
            double u0 = i / (double) steps, u1 = (i + 1) / (double) steps;
            for (int row = 0; row + 1 < rows.length; row++) {
                brush.with(LightBrush.BLADE, seed);
                blade(u0, rows[row], tail, head, half, outer, height, rise, power); blade(u1, rows[row], tail, head, half, outer, height, rise, power);
                blade(u1, rows[row + 1], tail, head, half, outer, height, rise, power); blade(u0, rows[row + 1], tail, head, half, outer, height, rise, power);
            }
            // The sheet is seen edge-on at eye level; its cutting edge has a body of its own there.
            if (i % 2 == 0) {
                double u2 = Math.min(1, u0 + 2D / steps); var a = blade(u0, 0, tail, head, half, outer, height, rise); var b = blade(u2, 0, tail, head, half, outer, height, rise);
                Vector3f rim = LightBrush.detailed() ? mix(colors.blast(), PALE, .35) : new Vector3f(1, .60F, .09F);
                brush.with(LightBrush.STREAK, seed).streak(a, b, width * thick(u0), width * thick(u2), rim, power * (float) (u0 * .95), power * (float) (u2 * .95), u0 * 9);
            }
        }
        // Hair-thin lines that the blade drags along behind its edge, each a little late and at its own depth.
        for (int line = 0, lines = FxSettings.extra(closeSweep ? 2 : 5); line < lines; line++) {
            var random = random(seed + 200 + line); double depth = .10 + .75 * random.nextDouble(), begin = random.nextDouble() * .45, end = Math.min(1, begin + .25 + .35 * random.nextDouble()), lift = (random.nextDouble() - .5) * .16; int parts = 9;
            for (int i = 0; i < parts; i++) {
                double u0 = begin + (end - begin) * i / parts, u1 = begin + (end - begin) * (i + 1) / parts; float from = (float) Math.sin(Math.PI * i / parts), to = (float) Math.sin(Math.PI * (i + 1) / parts);
                brush.with(LightBrush.STREAK, seed + line * 17).streak(blade(u0, depth, tail, head, half, outer, height + lift, rise), blade(u1, depth, tail, head, half, outer, height + lift, rise), .014, .014, mix(colors.hot(), WHITE, .5), power * from * .8F, power * to * .8F, u0 * 9);
            }
        }
    }
    private static double thick(double u) { return Math.pow(u, .65) * (1 - Math.pow(u, 12)); }
    private Vec3 blade(double u, double v, double tail, double head, double half, double outer, double height, double rise) {
        double s = tail + (head - tail) * u, angle = half * (1 - 2 * s), depth = outer * (cue.boss() ? .54 : .33) * thick(u), radius = outer - depth * v;
        // Leave the shallow echo and the shorter, first-person crescent on their own paths.
        double lift = cue.paving != null && outer > extent * .90 ? cue.paving.lift(s) * (1 - v) : 0;
        return point(Math.sin(angle) * radius, Math.cos(angle) * radius, SweepBlade.edgeHeight(cue.boss(), height, rise, s) + lift - depth * v * .22);
    }
    private void blade(double u, double v, double tail, double head, double half, double outer, double height, double rise, float power) {
        float plain = LightBrush.detailed() ? power : power * (float) ((1 - v) * (1 - v) * Math.min(1, u * 1.6)) * .8F;
        var edge = LightBrush.detailed() ? mix(colors.hot(), PALE, .25) : new Vector3f(1, .66F, .13F);
        brush.vertex(blade(u, v, tail, head, half, outer, height, rise), mix(edge, colors.tint(), Math.min(1, v * 1.5)), plain, u, v);
    }

    /**
     * A lunge is the body itself, see {@link LungeDash}: nothing may stand between it and whoever it comes for. Light only shows
     * the wind along both sides of the lane and the point where the blade stops.
     */
    private void thrust() {
        double body = LungeDash.reached(effect.entity()), tip = Math.min(extent * .96, (Double.isNaN(body) ? extent * .55 : body) + 1.15); if (cue.passing < 0) { cue.passing = tip; } tip = cue.passing;
        GlowPass.light(point(0, tip, 1), 3.4, colors.blast(), .8 * fading()); var random = random(3);
        for (int i = 0, strands = FxSettings.pieces(8) + FxSettings.extra(6); age < 4.5F && i < strands; i++) {
            double side = (i % 2 * 2 - 1) * zone.width() * (.72 + .26 * random.nextDouble()), high = .12 + random.nextDouble() * 1.1, from = tip * lazy((age + .4) / 4), to = tip * (.55 + .4 * random.nextDouble()) * ease((age + 1.2) / 2.2);
            if (to > from) { brush.with(LightBrush.STREAK, cue.seed + i * 13).streak(point(side, from, high), point(side, to, high), .003, i < 8 ? .020 : .010, mix(colors.blast(), PALE, random.nextDouble() * .6), 0, .75F * (1 - age / 4.5F), i); }
        }
        if (cue.felt != null) { struck(cue.felt); return; }
        if (age < 3) { brush.with(LightBrush.RAYS, cue.seed).rays(point(0, tip, 1.05), .42 + .20 * ease(age / 2), mix(colors.blast(), PALE, .4), (float) Math.exp(-age * .8) * (.25F + .75F * flash)); }
        if (age < 6) { float left = 1 - age / 6; brush.with(LightBrush.RING, cue.seed + 29).ring(point(0, tip, 1.05), effect.point(1, 0).subtract(effect.origin()), new Vec3(0, 1, 0), .18 + .62 * ease(age / 4), .05 + .07 * age / 6, mix(PALE, colors.blast(), .45), left * left * .7F); }
        sparks(point(0, tip, 1), effect.point(0, 1).subtract(effect.origin()), 12, .5, .04, 12, SPARK, 50, 0);
    }

    /**
     * The same end of a lunge for whoever it hit: a fist in the face, three claw marks across the view, and nothing on the attacker that
     * could be taken for a hit of their own. Where it came from shows on the edge of the picture, see {@link HurtEdge}.
     */
    private void struck(Vec3 fist) {
        var client = this.client.gameRenderer.getMainCamera(); var look = new Vec3(client.getLookVector()); var up = new Vec3(client.getUpVector()); var left = new Vec3(client.getLeftVector());
        // Three fingers across the view, down from past the other shoulder into the fist that stays there: each one solid claw mark, a point at
        // both ends and widest past its middle, that narrows and closes up towards the fist within three ticks. The first picture of the blow has them.
        int parts = 14, hand = CombatEffectsClient.striking(effect); var lines = new Vec3[3][]; var widths = new double[3][];
        for (int i = 0; i < 3; i++) {
            float t = age + .25F - i * .12F; if (t <= 0 || t >= 3) { continue; } double lift = .16 - i * .15, head = ease((t + .25) / 1.1), tail = .94 * lazy((t - .8) / 2.2), wide = (i == 1 ? .030 : .023) * (1 - .55 * lazy((t - 1) / 2)); lines[i] = new Vec3[parts + 1]; widths[i] = new double[parts + 1];
            for (int k = 0; k <= parts; k++) { double share = k / (double) parts; lines[i][k] = claw(look, up, left.scale(hand), tail + (head - tail) * share, lift); widths[i][k] = k == 0 || k == parts ? 0 : wide * Math.pow(Math.sin(Math.PI * Math.pow(share, 1.35)), .8); }
        }
        // Dark below, so that they stand on snow as well as in the dark, then the colour of the attack, then white.
        Vector3f[] heat = {CHAR, colors.blast(), mix(PALE, WHITE, .6)}; double[] part = {1, 1, .46}, rim = {.0045, 0, 0};
        for (int layer = 0; layer < heat.length; layer++) { for (int i = 0; i < 3; i++) { if (lines[i] == null) { continue; } var wide = widths[i].clone(); for (int k = 0; k < wide.length; k++) { wide[k] *= part[layer]; } brush.band(lines[i], wide, rim[layer], heat[layer], .5F + .5F * flash); } }
        var random = random(53); int count = FxSettings.pieces(9) + FxSettings.extra(4);
        for (int i = 0; i < count && brush.room(); i++) {
            double turn = random.nextDouble() * Math.PI * 2, speed = .05 + .09 * random.nextDouble(); var go = left.scale(Math.cos(turn) * speed).add(up.scale(Math.sin(turn) * speed * .8 + .03)).add(look.scale(.03 * random.nextDouble())); float lasts = 4 + 5 * random.nextFloat(), t = age - random.nextFloat() * .6F; if (t <= 0 || t >= lasts) { continue; }
            float share = t / lasts; brush.with(LightBrush.STREAK, i).streak(flight(fist, go, .012, Math.max(0, t - 1.1), fist.y - 1.3), flight(fist, go, .012, t, fist.y - 1.3), .001, .007 + .006 * random.nextDouble(), share < .3 ? PALE : SPARK, 0, 1 - share * share, i);
        }
    }
    /** A place on the way of a clawing hand over the view, at arm's length: high on the far side, a bow round the shoulder, down to where the fist stands. */
    private static Vec3 claw(Vec3 look, Vec3 up, Vec3 left, double share, double lift) { double x = 1.5 * share - 1; lift *= 1 - .45 * share; return look.scale(.80 - .10 * x * x).add(left.scale(x * .60 + lift * .40)).add(up.scale(-x * .33 + .12 * x * x - .07 + lift)); }

    /** A burst of light around one place. Its surface boils and tears; without that surface there are only its rays, a disc would stand there like the sun. */
    private void ball(Vec3 at, double radius, Vector3f color, float alpha) { if (LightBrush.detailed()) { brush.with(LightBrush.ORB, cue.seed).disc(at, radius, color, alpha); } else { brush.with(LightBrush.RAYS, cue.seed).rays(at, radius * 1.15, color, alpha); } }

    /** A cast that went off: the light it was made of runs out along the cells of its warning. No stone breaks, it only burns. */
    private void discharge() {
        GlowPass.light(origin.add(0, .9, 0), extent * 1.8, colors.blast(), 1.25 * fading());
        if (age < 6) { ball(origin.add(0, .30, 0), extent * (.14 + .22 * ease(age / 1.6)), mix(colors.hot(), WHITE, .5), (float) Math.exp(-age * .75) * (.3F + .7F * flash)); }
        if (age < 7) { float left = 1 - age / 7; brush.with(LightBrush.RING, cue.seed).flatRing(origin.add(0, .10, 0), extent * (.15 + .83 * ease(age / 3)), .10 + .16 * age / 7, colors.hot(), .8F * left * left); }
        // Floor arcs, airborne forks and the solid column share the same lightning setting.
        float strength = .35F + .65F * flash;
        var core = Discharge.core(flash);
        var ways = cue.bolts(); int beat = Discharge.beat(age, flash), shown = Math.max(5, FxSettings.pieces(ways.size()));
        for (int i = 0; age < 4.5F && i < Math.min(shown, ways.size()); i++) {
            var way = ways.get(i); var random = random(400 + i * 17 + beat * 101); if (beat > 1 && random.nextFloat() < .22F * beat) { continue; } double open = ease((age + .35) / 1.8) * (way.size() - 1); float power = (float) Math.pow(1 - age / 4.5F, .55) * (.7F + .3F * random.nextFloat()) * strength;
            Vec3 last = null; int seen = 0;
            for (int k = 0; k + 1 < way.size() && k < open; k++) {
                var from = way.get(k); var to = way.get(k + 1); if (last == null) { last = point(from[0], from[1], .10); }
                for (int half = 1; half <= 2; half++) {
                    // Corners lie on the floor, the middle of every wall kicks up: jagged from any side.
                    double share = half / 2D, jag = half == 1 ? .10 : .03; var next = point(Mth.lerp(share, from[0], to[0]) + (random.nextDouble() - .5) * jag, Mth.lerp(share, from[1], to[1]) + (random.nextDouble() - .5) * jag, half == 1 ? .10 + .42 * random.nextDouble() * random.nextDouble() : .06 + .08 * random.nextDouble());
                    brush.with(LightBrush.STREAK, cue.seed + i * 7).streak(last, next, .085, .085, colors.blast(), power * .75F, power * .75F, seen); brush.streak(last, next, .024, .024, core, power, power, seen++); last = next;
                }
            }
        }
        // A few leap clear of the floor, so the blow has height from the side as well.
        for (int i = 0, arcs = FxSettings.pieces(7); age > .4F && age < 4.4F && i < arcs && !ways.isEmpty(); i++) {
            var random = random(600 + i * 23 + beat * 131); var way = ways.get(random.nextInt(ways.size())); var from = way.get(random.nextInt(way.size())); var to = way.get(way.size() - 1); double high = .6 + .9 * random.nextDouble(); float power = (float) Math.pow(1 - age / 4.4F, .7) * .9F * strength; Vec3 last = null;
            for (int k = 0; k <= 7; k++) { double share = k / 7D, jag = k % 7 == 0 ? 0 : .22; var next = point(Mth.lerp(share, from[0], to[0]) + (random.nextDouble() - .5) * jag, Mth.lerp(share, from[1], to[1]) + (random.nextDouble() - .5) * jag, .06 + high * Math.sin(Math.PI * share) + (random.nextDouble() - .5) * jag); if (last != null) { brush.with(LightBrush.STREAK, i).streak(last, next, .05, .05, colors.blast(), power * .7F, power * .7F, k); brush.streak(last, next, .015, .015, core, power, power, k); } last = next; }
        }
        sparks(origin.add(0, .2, 0), null, 22, .42, .030, 10, colors.blast(), 60, 0);
        // What is left of the cast rises out of the seams and goes out.
        var random = random(77); int motes = FxSettings.pieces(34) + FxSettings.extra(14);
        for (int i = 0; i < motes && brush.room() && !ways.isEmpty(); i++) {
            var way = ways.get(random.nextInt(ways.size())); var at = way.get(random.nextInt(way.size())); float begun = 1.4F + 4.6F * random.nextFloat(), lasts = 7 + 5 * random.nextFloat(), t = age - begun; double speed = .05 + .07 * random.nextDouble(), sway = random.nextDouble() * 6.28, size = .035 + .045 * random.nextDouble(); if (t <= 0 || t >= lasts) { continue; }
            float share = t / lasts, power = Math.min(1, t / 1.5F) * (float) Math.pow(1 - share, .8) * (.75F + .25F * (float) Math.sin(t * 1.7 + sway)); double up = speed * t * (1 + .06 * t); var place = point(at[0] + .12 * Math.sin(t * .35 + sway), at[1] + .12 * Math.cos(t * .31 + sway), .06 + up);
            brush.with(LightBrush.ORB, i).disc(place, size * 2.4, mix(colors.hot(), WHITE, .35), power * .9F); brush.with(LightBrush.STREAK, i).streak(place.subtract(0, .10 + speed * 1.6, 0), place, .002, size * .55, colors.hot(), 0, power * .7F, i);
        }
    }

    /** A blow into the floor: a white core, jets of hot dirt, a wall of fire racing up the edge. */
    private void slam() {
        boolean boss = cue.boss();
        // A flash that lights the room, then a last breath from the cracks.
        GlowPass.light(origin.add(0, extent * .45, 0), extent * (boss ? 2.4 : 2), colors.blast(), (boss ? 2.1 : 1.3) * fading());
        if (age < 12) { GlowPass.warp(origin.add(0, .6, 0), extent * (.35 + 1.5 * ease(age / 11)), (boss ? 9 : 4) * Math.pow(1 - age / 12, 1.6)); }
        if (age < 6) { ball(origin.add(0, extent * .16, 0), extent * (.32 + .34 * ease(age / 2.5)), mix(colors.blast(), PALE, .3), (float) Math.exp(-age * .62) * (.25F + .75F * flash)); }
        var random = random(9); int jets = FxSettings.pieces(boss ? 20 : 10);
        for (int i = 0; i < jets; i++) {
            double angle = (i + random.nextDouble() * .8) * Math.PI * 2 / jets, start = extent * (.10 + .42 * random.nextDouble()), lean = .35 + random.nextDouble() * .75, length = extent * (boss ? .42 : .36) * (.5 + random.nextDouble()); float life = 4 + random.nextFloat() * 4.5F, t = age - random.nextFloat() * 1.2F; if (t <= 0 || t >= life) { continue; }
            var way = new Vec3(Math.sin(angle) * lean, 1, Math.cos(angle) * lean).normalize(); double shot = ease(t / 3.2), drained = Math.pow(t / life, 1.6); float power = (float) Math.pow(1 - t / life, 1.3);
            var root = point(Math.sin(angle) * start, Math.cos(angle) * start, 0); var turned = effect.point(way.x, way.z).subtract(effect.origin()).add(0, way.y, 0);
            brush.with(LightBrush.STREAK, cue.seed + i * 7).streak(root.add(turned.scale(length * drained)), root.add(turned.scale(length * (.25 + .75 * shot))), (boss ? .20 : .12) * (1 - drained * .6), .01, mix(DIRT, mix(colors.blast(), PALE, .35 * power), CombatCue.alight(t)), power, power * .7F, i);
        }
        // The edge of the warning goes up in one burst and is gone with it.
        float hot = CombatCue.alight(age); if (hot > 0) { curtain((boss ? 2.6 : 1.3) * (.45 + .55 * ease(age / 2)) * (.5 + .5 * hot), colors.blast(), hot * (.35F + .55F * flash)); }
        sparks(origin.add(0, .3, 0), null, boss ? 70 : 24, boss ? .78 : .5, .050, boss ? 24 : 15, SPARK, 60, 0);
    }

    /** A charge ploughs the air: two torn sheets thrown off the shoulders, strands dragged behind. */
    private void dash() {
        if (!GlowPass.collecting()) { edge(); }
        // The body arrives a few ticks after the server's clock; the fire stays on its shoulders until then.
        double front = progress * extent; float over = age - cue.length() - 3, power = progress < .985F && over < 0 ? 1 : Math.max(0, 1 - Math.max(over + 3, 0) / 3); if (power <= 0) { return; }
        GlowPass.light(point(0, Math.max(.3, front - .4), 1), 4.5, colors.blast(), 1.1 * power);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 7; i++) {
                double near = i / 7D, far = (i + 1) / 7D; brush.with(LightBrush.FLAME, cue.seed + side);
                var a = point(side * (.25 + zone.width() * 1.15 * Math.pow(near, .7)), Math.max(0, front + .7 - 3.2 * near), 0); var b = point(side * (.25 + zone.width() * 1.15 * Math.pow(far, .7)), Math.max(0, front + .7 - 3.2 * far), 0);
                brush.sheet(a, b, 1.7 - .9 * near, near * 3.2 - time * .35, far * 3.2 - time * .35, colors.blast(), power * (float) (1 - near), power * (float) (1 - far));
            }
        }
        var random = random(21);
        for (int i = 0, strands = FxSettings.pieces(16) + FxSettings.extra(10); i < strands; i++) {
            double side = (random.nextDouble() * 2 - 1) * zone.width(), high = .15 + random.nextDouble() * 2.1, length = 1.4 + random.nextDouble() * 2.6, beat = time * .16 + random.nextDouble(), back = (beat - Math.floor(beat)) * 1.6, to = front + .4 - back, from = Math.max(0, to - length); if (to <= from) { continue; }
            // Whoever it has just passed stands in the middle of them: right before the eyes they would be thick rods.
            var head = point(side, to, high); double slim = Mth.clamp((head.length() - .8) / 3.4, 0, 1); if (slim < .05) { continue; }
            brush.with(LightBrush.STREAK, cue.seed + i * 11).streak(point(side, from, high), head, (i < 16 ? .006 : .002) * slim, (i < 16 ? .05 : .016) * slim, mix(colors.blast(), PALE, random.nextDouble() * .7), 0, power * .75F, i);
        }
    }

    /**
     * A body at full speed runs into someone: a star on them in the red of the attack, held as long as the body stands still there,
     * then torn off to the side they are thrown to. Whoever is hit sees the shoulder itself, on one side of their view and hiding
     * nothing in the middle of it, and afterwards only the wind of the body going past there.
     */
    private void ram(ChargeRun.Hit hit, int clock) {
        float t = clock - hit.clock() + partial, held = Math.max(0, t - ChargeRun.HOLD); if (t < 0 || t > 16) { return; }
        var at = hit.own() ? hit.at() : hit.at().subtract(camera); double size = hit.own() ? .20 : .8; float rest = (float) Math.exp(-held * .8), glare = .30F + .70F * flash; var aside = effect.point(hit.side(), 0).subtract(effect.origin()); var up = new Vec3(0, 1, 0);
        GlowPass.light(at, 5.5, colors.blast(), 1.9 * rest * (.4F + .6F * flash)); if (t < 7) { GlowPass.warp(at, size * (.5 + 2.2 * ease(t / 6)), 6 * Math.pow(1 - t / 7, 1.5)); }
        if (!hit.own() && rest > .02F) {
            brush.with(LightBrush.RAYS, cue.seed).rays(at, size * (.85 + .55 * ease(t / 2)), colors.blast(), rest * glare * .45F);
        }
        if (!hit.own() && t < 7) { float left = 1 - t / 7; brush.with(LightBrush.RING, cue.seed + 3).ring(at, aside, up, size * (.25 + 1.25 * ease(t / 5)), size * (.07 + .10 * t / 7), mix(PALE, colors.blast(), .5 + .5 * t / 7), left * left * .85F); }
        if (hit.own()) {
            // The same star cut down to the shoulder itself, between it and the eye, for as long as the body stands still there.
            HitStar.paint(brush, colors, at, aside.add(0, .35, 0).normalize(), .15, .3, t * 1.6F, ChargeRun.HOLD, .4F + .6F * glare, cue.seed); swept(hit, at, held); return;
        }
        HitStar.paint(brush, colors, at, aside.add(0, .35, 0).normalize(), .95, 1, t, ChargeRun.HOLD, .4F + .6F * glare, cue.seed);
        // Torn off sideways once it lets go of them.
        var random = random(140); int torn = FxSettings.pieces(8) + FxSettings.extra(4);
        for (int i = 0; i < torn && brush.room(); i++) {
            float late = random.nextFloat() * 1.2F, lasts = 3.5F + 3 * random.nextFloat(), age = held - late; double high = (random.nextDouble() - .5) * 1.3 * size, ahead = random.nextDouble() * .5 * size, far = size * (1.2 + 2.4 * random.nextDouble()); if (age <= 0 || age >= lasts) { continue; }
            var from = at.add(0, high, 0).add(effect.point(0, ahead).subtract(effect.origin())); double head = ease(age / 2.2), tail = lazy(age / lasts); float power = 1 - age / lasts;
            brush.with(LightBrush.STREAK, cue.seed + i * 13).streak(from.add(aside.scale(far * tail)).add(0, high * tail, 0), from.add(aside.scale(far * head)).add(0, high * head, 0), .003, (i % 3 == 0 ? .05 : .025) * size, mix(colors.blast(), PALE, random.nextDouble()), 0, power * .9F, i);
        }
        sparks(at, aside.add(0, .35, 0).normalize(), 20, .58, .045, 13, SPARK, 150, t < age ? age - t : 0);
    }
    /** The wind and the splinters that a passing body drags along beside this player's head: down the lane, on its own side, thin. */
    private void swept(ChargeRun.Hit hit, Vec3 at, float held) {
        if (held <= 0 || held > 8) { return; } var random = random(140); var on = effect.point(0, 1).subtract(effect.origin()); var past = effect.point(-hit.side(), 0).subtract(effect.origin()); int count = FxSettings.pieces(17) + FxSettings.extra(9);
        for (int i = 0; i < count && brush.room(); i++) {
            float late = random.nextFloat() * 2.2F, lasts = 2.6F + 2 * random.nextFloat(), age = held - late; double high = (random.nextDouble() - .62) * .9, out = .42 + .55 * random.nextDouble(), from = -2.6 + .8 * random.nextDouble(); if (age <= 0 || age >= lasts) { continue; }
            var root = past.scale(out).add(0, high, 0); double head = from + 1.5 * age, tail = head - 1.1 * Math.min(1, age); float power = (float) Math.sin(Math.PI * age / lasts); boolean hot = i % 3 == 0;
            brush.with(LightBrush.STREAK, cue.seed + i * 13).streak(root.add(on.scale(tail)), root.add(on.scale(head)), .001, hot ? .015 : .008, hot ? mix(colors.blast(), PALE, .5) : WIND, 0, power * (hot ? .9F : .65F), i);
        }
    }
    /** Where a blow that strikes a whole area met someone in it. */
    private void wound(HitStar.Wound wound, int clock) {
        float t = clock - wound.clock() + partial; double size = cue.boss() ? .70 : .46; HitStar.paint(brush, colors, wound.at().subtract(camera), wound.way(), size, weight(), t, HitStar.HOLD, .4F + .6F * (.30F + .70F * flash), cue.seed + wound.id());
    }
    /** How heavy this blow is, 0 to 1. */
    private double weight() { return Mth.clamp((Recoil.weight(effect) - .8) / 1.2, 0, 1); }
    /** It missed this player: only its wind goes by, pale, on the side it passed. */
    private void passed(int clock) {
        var miss = cue.miss; if (miss == null) { return; } float t = clock - miss.clock() + partial; if (t < 0 || t > 6) { return; }
        var random = random(160); double sign = miss.side() < 0 ? -1 : 1, near = Math.abs(miss.side()), flank = Math.min(near - .35, zone.width() * .55); int count = FxSettings.pieces(18) + FxSettings.extra(8);
        for (int i = 0; i < count && brush.room(); i++) {
            double side = sign * Mth.lerp(random.nextDouble(), flank, near - .30), high = miss.height() - 1.1 + 1.5 * random.nextDouble(), speed = .9 + .7 * random.nextDouble(), begun = miss.along() - 2.6 + 1.4 * random.nextDouble(), length = 1.2 + 1.6 * random.nextDouble(); float lasts = 3 + 3 * random.nextFloat(); if (t >= lasts) { continue; }
            double to = begun + speed * t * 1.3, from = to - length * Math.min(1, t / 1.2); float power = (float) Math.sin(Math.PI * Math.min(1, (t + .6F) / (lasts + .6F))); double lift = .10 * t * (random.nextDouble() - .2);
            brush.with(LightBrush.STREAK, cue.seed + i * 19).streak(point(side, from, high), point(side + sign * .04 * t, to, high + lift * .3), .002, i % 4 == 0 ? .030 : .013, WIND, 0, power * .55F, i);
        }
    }

    /**
     * A blow thrown back by a shield. The rim of the shield lights up for a moment, what is left of the blow parts around it, and
     * the sparks go where the weapon went: back at the attacker, with a flatter spray torn off to either side.
     */
    private void guard() {
        boolean boss = cue.boss(), own = cue.guard != null; var at = own ? cue.guard.subtract(camera) : origin; double size = (own ? .62 : 1) * (boss ? 1.3 : 1), floor = origin.y - CombatEffect.GUARD_HEIGHT + .03;
        var way = effect.point(0, 1).subtract(effect.origin()); var side = effect.point(1, 0).subtract(effect.origin()); var up = new Vec3(0, 1, 0); float glare = .25F + .75F * flash;
        GlowPass.light(at.add(way.scale(.35)), boss ? 5.5 : 3.8, colors.blast(), (boss ? 1.7 : 1.2) * Math.exp(-age * .30) * (.4F + .6F * flash));
        if (age < 8) { GlowPass.warp(at, size * (.3 + 1.3 * ease(age / 7)), (boss ? 5 : 3) * Math.pow(1 - age / 8, 1.6)); }
        var front = at.add(way.scale(.10 * size));
        if (age < 5) {
            brush.with(LightBrush.ORB, cue.seed).disc(front, size * (.24 + .20 * ease(age / 2)), colors.hot(), (float) Math.exp(-age * .75) * glare);
            brush.with(LightBrush.RAYS, cue.seed).rays(front, size * (.75 + .65 * ease(age / 2.5)), colors.blast(), (float) Math.exp(-age * .62) * glare);
        }
        // The rim: as tall as a shield, bright at once and gone before it could be taken for a barrier. From inside it stands behind the shield in the hand.
        if (age < 6) { float left = 1 - age / 6; brush.with(LightBrush.RING, cue.seed).ring(own ? at.subtract(0, .48, 0) : at, side, up.scale(own ? 1 : 1.28), own ? .66 + .10 * ease(age / 3) : size * (.47 + .11 * ease(age / 3)), size * (.07 + .15 * left), mix(colors.tint(), WHITE, left * .8), (float) Math.pow(left, 1.2) * (.45F + .55F * flash)); }
        // Seen from inside this second wave would only be a thin circle around the view.
        if (!own && age > .6F && age < 8) { float t = (age - .6F) / 7.4F; brush.with(LightBrush.RING, cue.seed + 11).ring(front, side, up, size * (.55 + .85 * ease(t)), size * (.10 + .10 * t), colors.tint(), .55F * (float) Math.pow(1 - t, 1.8)); }
        // The rest of the blow, split by the shield and torn past both shoulders.
        // The light version shows of somebody else's guard only that it held: rim, flash and a few sparks.
        var random = random(17); int torn = !cue.mine && FxSettings.quality() == FxSettings.LIGHT ? 0 : FxSettings.pieces(own ? 7 : boss ? 16 : 11);
        for (int i = 0; i < torn && brush.room(); i++) {
            double angle = (i + random.nextDouble() * .7) * Math.PI * 2 / torn, reach = size * (own ? .45 + .45 * random.nextDouble() : .75 + .85 * random.nextDouble()), late = random.nextDouble() * .8, t = (age - late) / (4.5 + 2 * random.nextDouble()); if (t <= 0 || t >= 1) { continue; }
            var out = side.scale(Math.cos(angle)).add(up.scale(Math.sin(angle) * .8)); double to = ease(t * 1.5), from = lazy(t * 1.25); float power = (float) Math.pow(1 - t, 1.2);
            var tip = at.add(out.scale(size * .5 + reach * to)).add(way.scale(-reach * .62 * to * to)); var end = at.add(out.scale(size * .5 + reach * from)).add(way.scale(-reach * .62 * from * from));
            brush.with(LightBrush.STREAK, cue.seed + i * 7).streak(end, tip, .004, (own ? .026 : .046) * size, mix(SPARK, WHITE, .75 * power), 0, power * (own ? .6F : .85F), i);
        }
        sparks(front, way.add(0, .55, 0).normalize(), boss ? 60 : 38, boss ? .66 : .52, .046, boss ? 19 : 15, SPARK, 100, 0, floor);
        for (int sign = -1; sign <= 1; sign += 2) { sparks(front, side.scale(sign).add(way.scale(.35)).add(0, .25, 0).normalize(), boss ? 18 : 11, boss ? .58 : .46, .040, 11, SPARK, 101 + sign, 0, floor); }
    }

    private void shatter() {
        var at = CombatEffectsClient.chest(client.level, effect).subtract(camera); GlowPass.light(at, 3, CombatPalette.INTERRUPT.tint(), .6 * Math.exp(-age * .22));
        if (age < 6) { brush.with(LightBrush.RAYS, cue.seed).rays(at, 1.7 * (.5 + .5 * ease(age / 2)), colors.hot(), .75F * (float) Math.exp(-age * .55) * (.25F + .75F * flash)); }
        if (age < 8) { var side = LightBrush.level(at); brush.with(LightBrush.RING, cue.seed).ring(at, side, at.normalize().cross(side).normalize(), .3 + 1.7 * ease(age / 7), .16 + .12 * age / 8, colors.tint(), .7F * (float) Math.pow(1 - age / 8, 1.4)); }
        shards(at, 22, 1.9, .36F, CombatPalette.INTERRUPT, 24); sparks(at, null, 22, .46, .035, 14, CombatPalette.INTERRUPT.tint(), 70, 0);
    }

    private void arrival() {
        // Rank shows in height. On the floor even a boss leaves no more than two threads of light.
        boolean boss = effect.style() == CombatEffect.Style.BOSS, starred = effect.style() == CombatEffect.Style.STARRED; float shut = 1 - (float) lazy((progress - .35) / .65); double grown = ease(progress * 4);
        GlowPass.light(origin.add(0, boss ? 2.4 : 1.2, 0), boss ? 5.5 : 3.4, colors.tint(), (boss ? .8 : .7) * shut * grown);
        brush.with(LightBrush.BEAM, cue.seed).beam(origin, extent * (boss ? .62 : .95 - .55 * progress) * shut, (boss ? 11 : starred ? 6.5 : 3.6) * grown, colors.tint(), .85F * shut);
        if (boss || starred) { brush.with(LightBrush.BEAM, cue.seed + 5).beam(origin, extent * .20 * shut, (boss ? 14 : 8.5) * grown, colors.hot(), .9F * shut); }
        var random = random(5); int strands = FxSettings.pieces(boss ? 34 : starred ? 20 : 12);
        for (int i = 0; i < strands && brush.room(); i++) {
            double angle = random.nextDouble() * Math.PI * 2, radius = extent * (.25 + .7 * random.nextDouble()), late = random.nextDouble() * .45, t = (progress - late) / .5; if (t <= 0 || t >= 1) { continue; } double high = (boss ? 5.4 : starred ? 3.4 : 2.1) * t * (.6 + .7 * random.nextDouble()), turned = angle + t * 1.4, pull = 1 - .5 * t;
            var from = point(Math.sin(turned - .22) * radius * pull, Math.cos(turned - .22) * radius * pull, Math.max(0, high - .55)); var to = point(Math.sin(turned) * radius * pull, Math.cos(turned) * radius * pull, high);
            brush.with(LightBrush.STREAK, i * 7 + cue.seed).streak(from, to, .006, .045, mix(colors.tint(), WHITE, .25), 0, (float) Math.sin(Math.PI * t), i);
        }
    }

    private void shockwave() {
        boolean boss = cue.boss(); var chest = CombatEffectsClient.chest(client.level, effect).subtract(camera);
        if (effect.kind() == CombatEffect.Kind.DEFEAT) {
            // Narrow at first, thrown wide open, then pulled thin: a beam that only fades looks switched off.
            GlowPass.light(origin.add(0, boss ? 2.2 : 1.1, 0), boss ? 13 : 6.5, mix(colors.tint(), WHITE, boss ? .35 : .5), (boss ? 1.3 : .55) * Math.sqrt(1 - progress) + (boss ? 1.1 : .6) * Math.exp(-age * .25));
            if (boss && age < 14) { GlowPass.warp(origin.add(0, 1.6, 0), 1 + 8 * ease(age / 13), 7 * Math.pow(1 - age / 14, 1.6)); }
            float left = 1 - progress; double wide = (boss ? 1.7 : .6) * (.25 + ease(age / 4)) * Math.pow(left, 1.3);
            brush.with(LightBrush.BEAM, cue.seed).beam(origin, wide, (boss ? 18 : 6) * ease(age / 3.5), colors.tint(), .95F * (float) Math.pow(left, .7));
            brush.with(LightBrush.POOL, cue.seed).flatDisc(origin.add(0, .04, 0), (boss ? 3.6 : .8) * ease(age / 5), CombatPalette.floor(cue).tint(), (boss ? .7F : .5F) * (float) Math.pow(left, .8));
            if (age < 10) { brush.with(LightBrush.RAYS, cue.seed).disc(origin.add(0, boss ? 1.6 : 1, 0), (boss ? 5 : 2) * (.5 + .5 * ease(age / 3)), colors.hot(), (float) Math.exp(-age * .32) * (.25F + .75F * flash)); }
            shards(origin.add(0, boss ? 1.6 : 1, 0), boss ? 64 : 20, boss ? 4.6 : 2, boss ? .62F : .30F, boss ? CombatPalette.VICTORY : CombatPalette.STARRED, cue.length());
            sparks(origin.add(0, boss ? 1.4 : .9, 0), null, boss ? 80 : 26, boss ? .55 : .36, .012, boss ? 38 : 22, colors.tint(), 80, 0); return;
        }
        boolean seal = effect.style() == CombatEffect.Style.SEAL, rage = effect.style() == CombatEffect.Style.ENRAGE;
        // Light on the floor stays close to the body: a glowing floor would read as the next attack.
        GlowPass.light(chest.add(0, rage ? 1.4 : .4, 0), rage ? 6 : 5.5, colors.tint(), (rage ? 1.2 : .9) * Math.pow(1 - progress, .8));
        if (rage && age < 14) { GlowPass.warp(chest, 1 + 8 * ease(age / 13), 8 * Math.pow(1 - age / 14, 1.6)); }
        if (age < 9) { double wide = (rage ? 2.6 : 3) * (.45 + .55 * ease(age / 3)); float power = (float) Math.exp(-age * .4) * (.25F + .75F * flash); if (rage) { ball(chest, wide, colors.hot(), power); } else { brush.with(LightBrush.RAYS, cue.seed).rays(chest, wide, colors.hot(), power); } }
        if (rage) {
            // The fire that stays on it afterwards first erupts far over its head.
            var feet = chest.subtract(0, chest.y - origin.y, 0); float left = (float) Math.pow(1 - progress, 1.2); double up = ease(age / 3.5);
            brush.with(LightBrush.AURA, cue.seed).aura(feet, 2.1 + 1.1 * up, 7.5 * up * (.55 + .45 * left), .9, colors.tint(), left);
            brush.with(LightBrush.AURA, cue.seed + 40).aura(feet, 1.3 + .8 * up, 4.6 * up * (.5 + .5 * left), -.7, mix(colors.tint(), colors.hot(), .5), left * .55F);
            brush.with(LightBrush.BEAM, cue.seed + 9).beam(feet, .55 * left, 13 * ease(age / 3), colors.hot(), .8F * left);
        }
        if (seal && progress < .8F) {
            var random = random(31);
            for (int i = 0, strands = FxSettings.pieces(34); i < strands && brush.room(); i++) {
                var way = new Vec3(random.nextGaussian(), random.nextGaussian() * .8, random.nextGaussian()).normalize(); double t = (progress - random.nextDouble() * .35) / .4; if (t <= 0 || t >= 1) { continue; } double far = 4.5 * (1 - t * t);
                brush.with(LightBrush.STREAK, i * 5).streak(chest.add(way.scale(far + .9)), chest.add(way.scale(Math.max(1, far))), .008, .07, mix(colors.tint(), WHITE, t * .6), 0, (float) Math.sin(Math.PI * t), i);
            }
        } else if (!seal) { sparks(chest, null, 48, .6, rage ? .010 : .030, 24, colors.tint(), 90, 0); }
    }

    /** Fire that stays on a boss once it is enraged. */
    static void aura(LightBrush brush, Entity boss, Vec3 camera, float time, float partial) {
        var feet = boss.getPosition(partial).subtract(camera); double wide = boss.getBbWidth(), high = boss.getBbHeight(); var palette = CombatPalette.ENRAGE;
        GlowPass.light(feet.add(0, high * .6, 0), 5.5, palette.tint(), .72 + .10 * Math.sin(time * .43) + .07 * Math.sin(time * 1.13));
        double beat = 1 + .05 * Math.sin(time * .27) + .03 * Math.sin(time * .71);
        brush.with(LightBrush.AURA, 11).aura(feet, wide * 1.75 * beat, high * 1.55 * beat, wide * .55, palette.tint(), .95F);
        if (FxSettings.quality() > FxSettings.LIGHT) { brush.with(LightBrush.AURA, 90).aura(feet, wide * 1.15, high * .62 * beat, -wide * .6, mix(palette.tint(), palette.hot(), .5), .42F); }
        int embers = FxSettings.pieces(14) + FxSettings.extra(8);
        for (int i = 0; i < embers && brush.room(); i++) {
            double climb = time * (.028 + .012 * (i % 4) / 3) + i * .381, t = climb - Math.floor(climb); var random = new Random((long) Math.floor(climb) * 6151 + i * 97L); double angle = random.nextDouble() * Math.PI * 2 + t * 1.6, radius = wide * (.45 + .55 * random.nextDouble()), y = high * (.1 + 1.25 * t);
            var at = feet.add(Math.cos(angle) * radius, y, Math.sin(angle) * radius); brush.with(LightBrush.STREAK, i * 3).streak(at.add(0, -.16, 0), at, i < 14 ? .004 : .002, i < 14 ? .028 : .013, mix(palette.hot(), palette.tint(), t), 0, (float) Math.sin(Math.PI * t), i);
        }
    }

    /** Torn light along the edge of the zone, over the real floor. */
    private void curtain(double height, Vector3f color, float alpha) { curtain(height, color, alpha, Double.NEGATIVE_INFINITY); }
    /** @param passed how far along the attack its light has already gone out */
    private void curtain(double height, Vector3f color, float alpha, double passed) {
        var points = cue.rim(); int size = points.size(); if (alpha <= .003F) { return; } double along = 0;
        var base = new Vec3[size];
        boolean stepped = !cue.ground.steps().isEmpty();
        for (int i = 0; i < size; i++) {
            var flat = effect.point(points.get(i)[0], points.get(i)[1]).subtract(effect.origin());
            double top = stepped ? cue.ground.surface(flat.x, flat.z) : Double.NaN;
            base[i] = flat.add(0, Double.isFinite(top) ? top : cue.ground.height(flat.x, flat.z), 0);
        }
        brush.with(LightBrush.FLAME, cue.seed);
        for (int i = 0; i < size; i++) {
            var from = base[i]; var to = base[(i + 1) % size]; double step = from.distanceTo(to);
            // Skip the riser between two floor levels: a slanted strip there reads as a tear.
            if (Math.abs(from.y - to.y) <= .6) { brush.sheet(origin.add(from), origin.add(to), height, along, along + step, color, alpha * level(base, i) * ahead(points.get(i), passed), alpha * level(base, (i + 1) % size) * ahead(points.get((i + 1) % size), passed)); }
            along += step;
        }
        if (stepped) {
            // A narrow thread of light along the rim makes the change of level visible from above as well.
            brush.with(LightBrush.STREAK, cue.seed);
            for (int i = 0; i < size && brush.room(); i++) {
                Vec3 a = base[i], b = base[(i + 1) % size];
                if (Math.abs(a.y - b.y) < .24 || Math.abs(a.y - b.y) > 1.001) { continue; }
                if (!Double.isFinite(cue.ground.surface(a.x, a.z)) || !Double.isFinite(cue.ground.surface(b.x, b.z))) { continue; }
                Vec3 low = a.y < b.y ? a : b, high = a.y < b.y ? b : a;
                Vec3 crest = origin.add(low.lerp(high, .52)).add(0, (high.y - low.y) * .48 + .09, 0);
                brush.streak(origin.add(low), crest, .033, .058, color, alpha * .35F, alpha, i);
                brush.streak(crest, origin.add(high), .058, .031, color, alpha, alpha * .50F, i);
            }
        }
    }
    private static float ahead(double[] point, double passed) { return (float) Mth.clamp((point[1] - passed - .2) / .5, 0, 1); }
    /** 0 where the floor steps up or down, 1 a few points away, so the light ends softly there instead of with a hard side. */
    private static float level(Vec3[] base, int at) {
        for (int step = 1; step <= 4; step++) {
            if (Math.abs(base[(at + step) % base.length].y - base[at].y) > .6 || Math.abs(base[(at + base.length - step) % base.length].y - base[at].y) > .6) { return (step - 1) / 4F; }
        }
        return 1;
    }

    /**
     * Hot splinters drawn as short lines along their own path. They leave together, slow in the air, fall, skip once off
     * the floor and go out at different times. {@code way} aims them; null throws them up and out in all directions.
     */
    private void sparks(Vec3 at, Vec3 way, int full, double speed, double weight, float life, Vector3f color, int salt, float late) { sparks(at, way, full, speed, weight, life, color, salt, late, origin.y + .03); }
    private void sparks(Vec3 at, Vec3 way, int full, double speed, double weight, float life, Vector3f color, int salt, float late, double floor) {
        settling(at, way, FxSettings.extra(full * 2 / 3), speed, weight, life * 2.4F, color, salt, late, floor);
        int count = FxSettings.pieces(full); if (age - late > life * 1.1F + 2 || count == 0) { return; } var random = random(salt);
        for (int i = 0; i < count && brush.room(); i++) {
            double yaw = random.nextDouble() * Math.PI * 2, lift = way == null ? .15 + random.nextDouble() * 1.2 : random.nextDouble() * .7, flat = .35 + random.nextDouble() * .65; var go = new Vec3(Math.cos(yaw) * flat, lift, Math.sin(yaw) * flat);
            if (way != null) { go = way.scale(1.1).add(go.scale(.55)); }
            go = go.normalize().scale(speed * (.35 + .65 * random.nextDouble())); float lasts = life * (.4F + .6F * random.nextFloat()), t = age - late - random.nextFloat() * 1.5F; double size = .018 + .030 * random.nextDouble(); if (t <= 0 || t >= lasts) { continue; }
            float share = t / lasts, power = (1 - share * share) * (.65F + .35F * (float) Math.sin(t * 2.3 + i)); var tip = flight(at, go, weight, t, floor); var end = flight(at, go, weight, Math.max(0, t - 1.5 + share * .6), floor);
            brush.with(LightBrush.STREAK, i).streak(end, tip, .003, size * (1 - share * .5), share < .3 ? mix(PALE, color, share / .3) : color, 0, power, i);
        }
    }
    /** Finer grains among the splinters that fall slower, come to rest and glow out on the floor. */
    private void settling(Vec3 at, Vec3 way, int count, double speed, double weight, float life, Vector3f color, int salt, float late, double floor) {
        if (count == 0 || age - late > life + 2) { return; } var random = random(salt + 700);
        for (int i = 0; i < count; i++) {
            double yaw = random.nextDouble() * Math.PI * 2, flat = .35 + random.nextDouble() * .65; var go = new Vec3(Math.cos(yaw) * flat, .25 + random.nextDouble() * 1.1, Math.sin(yaw) * flat); if (way != null) { go = way.scale(.8).add(go.scale(.8)); }
            go = go.normalize().scale(speed * (.25 + .55 * random.nextDouble())); float lasts = life * (.45F + .55F * random.nextFloat()), t = age - late - random.nextFloat() * 2; double size = .007 + .010 * random.nextDouble(); if (t <= 0 || t >= lasts) { continue; }
            float share = t / lasts, power = (float) Math.pow(1 - share, .8) * (.6F + .4F * (float) Math.sin(t * .9 + i * 2.1)); var tip = flight(at, go, weight * .7, t, floor); var end = flight(at, go, weight * .7, Math.max(0, t - .8), floor); if (tip.distanceToSqr(end) < 4.0E-4) { end = tip.add(0, .02, 0); }
            brush.with(LightBrush.STREAK, i).streak(end, tip, size * .5, size, share < .15 ? PALE : color, power * .5F, power, i);
        }
    }
    /** Where something thrown is after some ticks, with air drag, gravity and one low skip off the floor. */
    public static Vec3 flight(Vec3 at, Vec3 speed, double weight, double t, double floor) {
        double drag = .11, far = (1 - Math.exp(-drag * t)) / drag, y = at.y + speed.y * far - weight * t * t / 2; double under = floor - y; if (under > 0) { y = floor + under * .5 * Math.exp(-under * .7); }
        return new Vec3(at.x + speed.x * far, y, at.z + speed.z * far);
    }

    /** Solid crystal splinters, lit from one side, that burst, hang, tumble and shrink out one after another. */
    private void shards(Vec3 at, int full, double reach, float size, CombatPalette colors, float life) {
        int count = FxSettings.pieces(full); var random = random(2);
        for (int i = 0; i < count && brush.room(); i++) {
            double yaw = random.nextDouble() * Math.PI * 2, lift = random.nextDouble() * 1.6 - .5, flat = Math.sqrt(Math.max(0, 1 - Math.min(1, lift * lift))), far = reach * (.30 + random.nextDouble() * .70) * (1 - Math.exp(-age * .30)); float lasts = life * (.45F + .55F * random.nextFloat()), share = age / lasts;
            double length = size * (.45 + random.nextDouble() * .75), wide = length * (.20 + .16 * random.nextDouble()), sink = .0035 * age * age * random.nextDouble(); double tiltX = random.nextDouble() * 6.28 + age * (random.nextDouble() - .5) * .42, tiltY = random.nextDouble() * 6.28 + age * (random.nextDouble() - .5) * .55; boolean pale = random.nextInt(4) == 0; if (share >= 1) { continue; }
            double left = 1 - Math.pow(share, 3); length *= left; wide *= left; var center = at.add(Math.cos(yaw) * flat * far, lift * far * .75 - sink, Math.sin(yaw) * flat * far);
            var axis = new Vec3(Math.cos(tiltY) * Math.sin(tiltX), Math.cos(tiltX), Math.sin(tiltY) * Math.sin(tiltX)); var side = axis.cross(new Vec3(.31, .22, .92)).normalize(); var other = axis.cross(side); Vec3 top = axis.scale(length), bottom = axis.scale(-length * .62); var belt = new Vec3[5];
            for (int k = 0; k < 5; k++) { double a = k * Math.PI * 2 / 5; belt[k] = side.scale(Math.cos(a) * wide).add(other.scale(Math.sin(a) * wide)).add(axis.scale(length * .12 * (k % 2))); }
            var tint = pale ? colors.hot() : colors.tint(); brush.with(LightBrush.FACET, i * 5);
            for (int k = 0; k < 5; k++) { face(center, top, belt[k], belt[(k + 1) % 5], tint); face(center, bottom, belt[(k + 1) % 5], belt[k], tint); }
        }
    }
    private void face(Vec3 center, Vec3 a, Vec3 b, Vec3 c, Vector3f tint) {
        var normal = b.subtract(a).cross(c.subtract(a)).normalize(); if (normal.dot(a.add(b).add(c)) < 0) { normal = normal.scale(-1); }
        var middle = center.add(a.add(b).add(c).scale(1 / 3D)); if (normal.dot(middle) > 0) { return; }
        // Dark on the far side of the light, a hard glint where a face mirrors it towards the camera.
        double lit = Math.max(0, normal.dot(SUN)), gleam = Math.pow(Math.max(0, normal.scale(2 * normal.dot(SUN)).subtract(SUN).dot(middle.normalize().scale(-1))), 9); float shade = (float) (.34 + .66 * lit);
        brush.facet(center.add(a), center.add(b), center.add(c), new Vector3f(tint).mul(shade).lerp(WHITE, (float) Math.min(.85, gleam)), LightBrush.detailed() ? 1 : .8F);
    }
}
