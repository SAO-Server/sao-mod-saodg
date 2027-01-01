package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** Line work inside one zone, in the attack's frame. Built once per cue. */
final class ZoneShapes {
    record Cell(double side, double along, float noise) {}
    record Wall(double side, double along, double toSide, double toAlong, double sweep) {}
    /** One stretch of a crack. {@code from} and {@code to} are 0 at the blow and 1 at the tip, for growth and taper. */
    record Crack(double side, double along, double toSide, double toAlong, double width, double toWidth, double from) {}

    /** Edge points with the direction, per block of distance, that keeps both neighbouring edges parallel: {side, along, outSide, outAlong}. */
    static List<double[]> rim(AttackZone zone) {
        var points = zone.outline(.3); var result = new ArrayList<double[]>(); int size = points.size(); double middleSide = 0, middleAlong = 0;
        for (var point : points) { middleSide += point[0] / size; middleAlong += point[1] / size; }
        for (int i = 0; i < size; i++) {
            var before = points.get((i + size - 1) % size); var at = points.get(i); var after = points.get((i + 1) % size);
            double[] first = normal(before, at, middleSide, middleAlong), second = normal(at, after, middleSide, middleAlong);
            double x = first[0] + second[0], y = first[1] + second[1], length = Math.max(.35, x * first[0] + y * first[1]);
            result.add(new double[] {at[0], at[1], x / length, y / length});
        }
        return result;
    }
    private static double[] normal(double[] from, double[] to, double middleSide, double middleAlong) {
        double x = to[1] - from[1], y = from[0] - to[0], length = Math.max(1.0E-9, Math.hypot(x, y));
        double sign = x * (from[0] - middleSide) + y * (from[1] - middleAlong) < 0 ? -1 : 1; return new double[] {sign * x / length, sign * y / length};
    }
    /** Honeycomb centres inside the zone, on the same grid as the shader. */
    static List<Cell> cells(AttackZone zone, double size, int seed) {
        var result = new ArrayList<Cell>(); var random = new Random(seed); double row = size * Math.sqrt(3) / 2; int reach = (int) Math.ceil(zone.extent() / row) + 1;
        for (int j = -reach; j <= reach; j++) { for (int i = -reach - 1; i <= reach + 1; i++) {
            double side = (i + ((j & 1) == 0 ? 0 : .5)) * size, along = j * row; float noise = random.nextFloat();
            if (zone.distance(side, along) < -size * .3) { result.add(new Cell(side, along, noise)); }
        } }
        return result;
    }
    /** Cell walls, each once, trimmed where they would cross the edge. */
    static List<Wall> walls(AttackZone zone, double size) {
        var result = new ArrayList<Wall>(); double row = size * Math.sqrt(3) / 2, corner = size / Math.sqrt(3); int reach = (int) Math.ceil(zone.extent() / row) + 2;
        for (int j = -reach; j <= reach; j++) { for (int i = -reach - 1; i <= reach + 1; i++) {
            double side = (i + ((j & 1) == 0 ? 0 : .5)) * size, along = j * row;
            for (int k = 0; k < 3; k++) {
                double a = (k + .5) * Math.PI / 3, b = a - Math.PI / 3; double[] from = {side + Math.cos(b) * corner, along + Math.sin(b) * corner}, to = {side + Math.cos(a) * corner, along + Math.sin(a) * corner};
                boolean fromInside = zone.distance(from[0], from[1]) < -.09, toInside = zone.distance(to[0], to[1]) < -.09; if (!fromInside && !toInside) { continue; }
                if (!fromInside) { trim(zone, to, from); } else if (!toInside) { trim(zone, from, to); }
                if (Math.hypot(to[0] - from[0], to[1] - from[1]) > .01) { result.add(new Wall(from[0], from[1], to[0], to[1], zone.sweep((from[0] + to[0]) / 2, (from[1] + to[1]) / 2))); }
            }
        } }
        return result;
    }
    /** What a discharge burns into the floor: the ways its lightning took, whole from the middle to the edge and thinner on the way there. */
    static List<Crack> seams(AttackZone zone, List<List<double[]>> bolts) {
        var result = new ArrayList<Crack>();
        for (var way : bolts) { for (int i = 0; i + 1 < way.size(); i++) { var a = way.get(i); var b = way.get(i + 1); double from = zone.sweep(a[0], a[1]), to = zone.sweep(b[0], b[1]); result.add(new Crack(a[0], a[1], b[0], b[1], .15 - .10 * from, .15 - .10 * to, Math.min(from, to))); } }
        return result;
    }
    /** Ways of lightning along the cell walls, from the middle out to the edge. Each one is a list of corners {side, along}. */
    static List<List<double[]>> bolts(AttackZone zone, List<Wall> walls, int count, int seed) {
        var next = new HashMap<Long, List<double[]>>(); double[] start = null;
        for (var wall : walls) {
            double[] a = {wall.side(), wall.along()}, b = {wall.toSide(), wall.toAlong()}; next.computeIfAbsent(key(a), k -> new ArrayList<>()).add(b); next.computeIfAbsent(key(b), k -> new ArrayList<>()).add(a);
            for (var at : List.of(a, b)) { if (start == null || Math.hypot(at[0], at[1]) < Math.hypot(start[0], start[1])) { start = at; } }
        }
        var result = new ArrayList<List<double[]>>(); var random = new Random(seed * 31L + 19); if (start == null) { return result; }
        for (int i = 0; i < count; i++) {
            double angle = (i + random.nextDouble() * .6) * Math.PI * 2 / count, x = Math.sin(angle), y = Math.cos(angle); var way = new ArrayList<double[]>(); var seen = new HashSet<Long>(); var at = start;
            while (at != null && way.size() < 40) {
                way.add(at); seen.add(key(at)); double[] best = null; double most = .02;
                for (var to : next.getOrDefault(key(at), List.of())) {
                    if (seen.contains(key(to))) { continue; } double forward = ((to[0] - at[0]) * x + (to[1] - at[1]) * y) / Math.max(.01, Math.hypot(to[0] - at[0], to[1] - at[1])) + random.nextDouble() * .5; if (forward > most) { most = forward; best = to; }
                }
                at = best;
            }
            if (way.size() > 1) { result.add(way); }
        }
        return result;
    }
    /** Corners are reached from three sides, a hair apart. */
    private static long key(double[] at) { return Math.round(at[0] * 47.31) * 1_000_003L + Math.round(at[1] * 47.31); }
    private static void trim(AttackZone zone, double[] inside, double[] outside) {
        double low = 0, high = 1;
        for (int i = 0; i < 7; i++) { double at = (low + high) / 2; if (zone.distance(inside[0] + (outside[0] - inside[0]) * at, inside[1] + (outside[1] - inside[1]) * at) < -.09) { low = at; } else { high = at; } }
        double x = inside[0] + (outside[0] - inside[0]) * low, y = inside[1] + (outside[1] - inside[1]) * low; outside[0] = x; outside[1] = y;
    }

    /** Broken floor left by a heavy blow: jagged forks from where it landed, gouges along the arc of a cleave, or furrows down a lane. */
    static List<Crack> cracks(AttackZone zone, int seed) {
        var result = new ArrayList<Crack>(); var random = new Random(seed * 31L + 7);
        if (zone.shape() == AttackZone.Shape.CIRCLE) {
            int arms = zone.extent() > 3.5 ? 9 : 6; double turn = random.nextDouble() * Math.PI * 2, width = Math.min(.17, .05 + zone.extent() * .024);
            for (int i = 0; i < arms; i++) {
                double angle = turn + (i + random.nextDouble() * .5 - .25) * Math.PI * 2 / arms;
                fork(result, random, zone, .12 * Math.sin(angle), .12 * Math.cos(angle), angle, zone.extent() * (.55 + random.nextDouble() * .38), width, 0, 2);
            }
        } else if (zone.shape() == AttackZone.Shape.CONE) {
            for (int line = 0; line < 3; line++) {
                double radius = zone.extent() * (.55 + line * .15), from = -zone.width() * (.72 - line * .1 + random.nextDouble() * .1), to = zone.width() * (.72 - line * .1 + random.nextDouble() * .1); int steps = (int) Math.ceil((to - from) * radius / .45);
                double[] last = null;
                for (int i = 0; i <= steps; i++) {
                    double t = i / (double) steps, angle = from + (to - from) * t, r = radius + (random.nextDouble() - .5) * .14; double[] at = {Math.sin(angle) * r, Math.cos(angle) * r};
                    if (last != null) { result.add(new Crack(last[0], last[1], at[0], at[1], .11 * Math.sin(Math.PI * (i - 1D) / steps), .11 * Math.sin(Math.PI * t), t * .8)); }
                    last = at;
                }
            }
        } else {
            for (int line = -1; line <= 1; line++) {
                double from = zone.extent() * (.06 + .16 * random.nextDouble()), to = zone.extent() * (.98 - .2 * random.nextDouble()); int steps = (int) Math.ceil((to - from) / .4); double[] last = null;
                for (int i = 0; i <= steps; i++) {
                    double t = i / (double) steps; double[] at = {line * zone.width() * .52 + (random.nextDouble() - .5) * zone.width() * .22, from + (to - from) * t};
                    if (last != null) { result.add(new Crack(last[0], last[1], at[0], at[1], .10 * Math.sin(Math.PI * (i - 1D) / steps), .10 * Math.sin(Math.PI * t), t * .8)); }
                    last = at;
                }
            }
        }
        return result;
    }
    private static void fork(List<Crack> out, Random random, AttackZone zone, double side, double along, double angle, double length, double width, double start, int depth) {
        double travelled = 0;
        while (travelled < length && out.size() < 260) {
            double step = Math.min(length - travelled, .28 + random.nextDouble() * .42), bend = angle + (random.nextDouble() - .5) * 1.15, toSide = side + Math.sin(bend) * step, toAlong = along + Math.cos(bend) * step;
            if (zone.distance(toSide, toAlong) > -.05) { return; }
            double before = travelled / length, after = (travelled + step) / length;
            out.add(new Crack(side, along, toSide, toAlong, width * (1 - before * .8), width * (1 - after * .92), start + (1 - start) * before));
            if (depth > 0 && travelled > .3 && random.nextInt(5) < 2) {
                fork(out, random, zone, toSide, toAlong, bend + (random.nextBoolean() ? 1 : -1) * (.55 + random.nextDouble() * .5), (length - travelled) * (.35 + random.nextDouble() * .3), width * (1 - after) * .75 + .01, start + (1 - start) * after, depth - 1);
            }
            side = toSide; along = toAlong; travelled += step;
        }
    }
    private ZoneShapes() {}
}
