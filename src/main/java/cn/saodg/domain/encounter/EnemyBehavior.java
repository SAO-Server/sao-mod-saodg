package cn.saodg.domain.encounter;

/** Immutable per-wave combat configuration. Geometry and timing never depend on client animation. */
public record EnemyBehavior(Role role, int windupTicks, int recoveryTicks, double engageRange, double extent,
                            double halfWidth, double halfAngleDegrees, double damageScale, double movementSpeed, boolean interruptible) {
    public enum Role { VANGUARD, DUELIST, CHANNELER }
    public EnemyBehavior {
        if (role == null || windupTicks < 12 || windupTicks > 200 || recoveryTicks < 10 || recoveryTicks > 1200
                || !Double.isFinite(engageRange) || engageRange < 1 || engageRange > 24
                || !Double.isFinite(extent) || extent < 1 || extent > 8
                || !Double.isFinite(halfWidth) || halfWidth < .25 || halfWidth > 3
                || !Double.isFinite(halfAngleDegrees) || halfAngleDegrees < 15 || halfAngleDegrees > 90
                || !Double.isFinite(damageScale) || damageScale < 0 || damageScale > 4
                || !Double.isFinite(movementSpeed) || movementSpeed < .05 || movementSpeed > .4
                || role != Role.CHANNELER && extent > engageRange) { throw new IllegalArgumentException("invalid enemy behavior"); }
    }
    /** x/z are relative to the fixed telegraph origin; facing must be a unit vector. */
    public boolean contains(double x, double z, double facingX, double facingZ) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(facingX) || !Double.isFinite(facingZ)
                || Math.abs(facingX * facingX + facingZ * facingZ - 1) > .0001) { return false; }
        double squared = x * x + z * z, along = x * facingX + z * facingZ;
        return switch (role) {
            case CHANNELER -> squared <= extent * extent + .000001;
            case VANGUARD -> squared <= extent * extent + .000001 && (squared < .000001 || along / Math.sqrt(squared) + .000001 >= Math.cos(Math.toRadians(halfAngleDegrees)));
            case DUELIST -> along >= -.000001 && along <= extent + .000001 && squared - along * along <= halfWidth * halfWidth + .000001;
        };
    }
}
