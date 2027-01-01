package cn.saodg.domain.encounter;

import java.util.ArrayList;
import java.util.List;

/**
 * Ground area an attack can hit, in the attack's own frame: {@code side} is to the right of the facing, {@code along} is
 * forward. Telegraphs are drawn from this shape, so the warning players read matches the area the server tests.
 * {@code width} is the half angle in radians for a cone, the half width in blocks for a lane and unused for a circle.
 */
public record AttackZone(Shape shape, double extent, double width) {
    public enum Shape { CIRCLE, CONE, LANE }
    public static final double MAX_EXTENT = 32;

    public AttackZone {
        if (shape == null || !Double.isFinite(extent) || extent <= 0 || extent > MAX_EXTENT || !Double.isFinite(width) || width < 0
                || shape == Shape.CONE && (width <= 0 || width > Math.PI) || shape == Shape.LANE && (width <= 0 || width > MAX_EXTENT)) {
            throw new IllegalArgumentException("invalid attack zone");
        }
    }
    public static AttackZone circle(double radius) { return new AttackZone(Shape.CIRCLE, radius, 0); }
    public static AttackZone of(EnemyBehavior behavior) {
        return switch (behavior.role()) {
            case CHANNELER -> circle(behavior.extent());
            case VANGUARD -> new AttackZone(Shape.CONE, behavior.extent(), Math.toRadians(behavior.halfAngleDegrees()));
            case DUELIST -> new AttackZone(Shape.LANE, behavior.extent(), behavior.halfWidth());
        };
    }
    /** Attack kinds follow {@link SentinelCadence}: 0 cleave, 1 slam, 2 charge. */
    public static AttackZone of(BossDefinition definition, int kind, double chargeDistance) {
        return switch (kind) {
            case 0 -> new AttackZone(Shape.CONE, definition.cleaveRadius(), Math.acos(.35));
            case 1 -> circle(definition.slamRadius());
            case 2 -> new AttackZone(Shape.LANE, chargeDistance, definition.chargeWidth());
            default -> throw new IllegalArgumentException("unknown boss attack");
        };
    }

    /** Signed distance to the edge in blocks; negative inside. The client shader evaluates the same formula per pixel. */
    public double distance(double side, double along) {
        double x = Math.abs(side);
        switch (shape) {
            case CIRCLE: return Math.hypot(x, along) - extent;
            case LANE: {
                double dx = x - width, dz = Math.abs(along - extent / 2) - extent / 2;
                return Math.hypot(Math.max(dx, 0), Math.max(dz, 0)) + Math.min(Math.max(dx, dz), 0);
            }
            default: {
                double sin = Math.sin(width), cos = Math.cos(width), radial = Math.hypot(x, along) - extent;
                double nearest = Math.max(0, Math.min(extent, x * sin + along * cos));
                double edge = Math.hypot(x - sin * nearest, along - cos * nearest);
                return Math.max(radial, edge * Math.signum(cos * x - sin * along));
            }
        }
    }
    /** How far through the windup sweep a point is reached: 0 at the attacker or centre, 1 at the far edge. */
    public double sweep(double side, double along) { return (shape == Shape.LANE ? along : Math.hypot(side, along)) / extent; }

    /** Closed boundary, points at most {@code spacing} blocks apart, as {side, along} pairs. */
    public List<double[]> outline(double spacing) {
        if (!Double.isFinite(spacing) || spacing <= 0) { throw new IllegalArgumentException("invalid outline spacing"); }
        List<double[]> points = new ArrayList<>();
        switch (shape) {
            case CIRCLE -> arc(points, -Math.PI, Math.PI, spacing);
            case CONE -> {
                line(points, 0, 0, -Math.sin(width) * extent, Math.cos(width) * extent, spacing);
                arc(points, -width, width, spacing);
                line(points, Math.sin(width) * extent, Math.cos(width) * extent, 0, 0, spacing);
            }
            case LANE -> {
                line(points, -width, 0, -width, extent, spacing); line(points, -width, extent, width, extent, spacing);
                line(points, width, extent, width, 0, spacing); line(points, width, 0, -width, 0, spacing);
            }
        }
        return points;
    }
    private void arc(List<double[]> out, double from, double to, double spacing) {
        int steps = Math.max(3, (int) Math.ceil((to - from) * extent / spacing));
        for (int i = 0; i < steps; i++) {
            double angle = from + (to - from) * i / steps;
            out.add(new double[] {Math.sin(angle) * extent, Math.cos(angle) * extent});
        }
    }
    private static void line(List<double[]> out, double x, double z, double toX, double toZ, double spacing) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(toX - x, toZ - z) / spacing));
        for (int i = 0; i < steps; i++) { double t = i / (double) steps; out.add(new double[] {x + (toX - x) * t, z + (toZ - z) * t}); }
    }
}
