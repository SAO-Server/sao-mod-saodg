package cn.saodg.client;

/**
 * Body language of a dungeon enemy: raise and hold through the windup, strike when it lands, hang open while recovering,
 * reel when broken. Angles are radians in the humanoid model's own axes; {@link #amount} blends over the vanilla pose.
 */
record AttackPose(float amount, float lean, float twist, float nod, float rightX, float rightY, float rightZ, float leftX, float leftY, float leftZ, float stride) {
    enum Move { REST, WINDUP, STRIKE, RECOVER, REEL, /** The weapon bounced off a guard. */ RECOIL }
    /** Attacks a pose exists for. The first three match the roles of ordinary enemies, the rest the boss' attack kinds. */
    enum Kind { SWEEP, THRUST, CAST, CLEAVE, SLAM, CHARGE }
    static final AttackPose NONE = new AttackPose(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    /** Arms down, open to a counter attack. */
    private static final AttackPose OPEN = new AttackPose(1, .16F, 0, .38F, -.12F, 0, .10F, -.05F, 0, -.10F, .10F), REELING = new AttackPose(1, -.34F, .18F, -.55F, -.75F, .25F, 1.05F, -.55F, -.2F, -1.15F, -.35F),
            BOUNCED = new AttackPose(1, -.24F, .42F, -.22F, -2.25F, .30F, .62F, -.35F, -.1F, -.62F, -.40F);
    static final float RAISE_TICKS = 7, STRIKE_TICKS = 2.2F, HOLD_TICKS = 6, SETTLE_TICKS = 9, REEL_TICKS = 13, RECOIL_TICKS = 11;

    /** @param age ticks in this move  @param tension how close the windup is to landing, 0 to 1 */
    static AttackPose of(Kind kind, Move move, float age, float tension, float time) {
        return switch (move) {
            case REST -> NONE;
            case WINDUP -> {
                // Up quickly so the threat is seen at once, then a slow draw that never quite stops, with a tremor near the end.
                // Just before it lets go it coils once more, further than it has been: that is the "now" a player reads.
                float raised = out(age / RAISE_TICKS) * .88F + .12F * tension + COIL * coil(tension), shake = tension * tension * .035F * (float) Math.sin(time * 2.4F);
                yield windup(kind).scaled(raised, shake);
            }
            case STRIKE -> age < STRIKE_TICKS ? windup(kind).scaled(1 + COIL, 0).to(strike(kind), snap(age / STRIKE_TICKS)) : age < STRIKE_TICKS + HOLD_TICKS ? strike(kind) : strike(kind).to(OPEN, smooth((age - STRIKE_TICKS - HOLD_TICKS) / SETTLE_TICKS));
            case RECOVER -> OPEN.scaled(1, .03F * (float) Math.sin(time * .22F));
            case RECOIL -> { float t = age / RECOIL_TICKS; var thrown = strike(kind).to(BOUNCED, heavy(kind) ? .55F : 1); yield t < .2F ? strike(kind).to(thrown, out(t / .2F)) : thrown.to(OPEN, smooth((t - .2F) / .8F)); }
            case REEL -> { float t = age / REEL_TICKS; yield t < .22F ? NONE.to(REELING, out(t / .22F)) : REELING.to(OPEN, smooth((t - .22F) / .78F)); }
        };
    }
    /** Most of the last coil shows in the body going down, see {@link #press}. */
    private static final float COIL = .14F;
    /** It is done before the strike leaves, however short the windup. */
    private static float coil(float tension) { return smooth((tension - .70F) / .18F); }
    /**
     * How far the body is pressed down onto its feet, as a share of its height; below zero it is stretched. It crouches with the
     * last coil, reaches out as the blow travels and drops with its whole weight as it lands.
     */
    static float press(Move move, float age, float tension) {
        return switch (move) {
            case WINDUP -> .10F * coil(tension);
            case STRIKE -> { float over = age - STRIKE_TICKS; yield over < 0 ? mix(.10F, -.07F, smooth(age / (STRIKE_TICKS * .8F))) : mix(-.07F, .13F, smooth(over / .6F)) * (float) Math.exp(-Math.max(0, over - 1.6F) * .40F); }
            default -> 0;
        };
    }
    /** A boss gives way less. */
    private static boolean heavy(Kind kind) { return kind == Kind.CLEAVE || kind == Kind.SLAM || kind == Kind.CHARGE; }
    private static AttackPose windup(Kind kind) {
        return switch (kind) {
            case SWEEP -> new AttackPose(1, -.10F, .75F, -.08F, -2.30F, .35F, -.45F, -.95F, -.35F, -.10F, .28F);
            case THRUST -> new AttackPose(1, -.05F, .95F, .02F, .55F, .10F, .22F, -1.50F, -.20F, 0, .42F);
            case CAST -> new AttackPose(1, -.10F, 0, -.42F, -2.70F, 0, -.46F, -2.70F, 0, .46F, .08F);
            case CLEAVE -> new AttackPose(1, -.16F, .95F, -.05F, -2.55F, .45F, -.30F, -2.20F, .75F, .15F, .38F);
            case SLAM -> new AttackPose(1, -.24F, 0, -.36F, -2.95F, -.10F, -.16F, -2.95F, .10F, .16F, .22F);
            case CHARGE -> new AttackPose(1, .42F, .35F, -.30F, .95F, 0, .30F, .95F, 0, -.30F, .62F);
        };
    }
    private static AttackPose strike(Kind kind) {
        return switch (kind) {
            case SWEEP -> new AttackPose(1, .18F, -.75F, .10F, -1.25F, -.95F, -.10F, .45F, .20F, -.35F, -.45F);
            case THRUST -> new AttackPose(1, .30F, -.55F, -.05F, -1.92F, -.05F, 0, .60F, .10F, -.25F, -.62F);
            case CAST -> new AttackPose(1, .26F, 0, .30F, -.95F, -.35F, .25F, -.95F, .35F, -.25F, -.22F);
            case CLEAVE -> new AttackPose(1, .30F, -.95F, .18F, -1.05F, -1.10F, -.15F, -1.30F, -.55F, -.25F, -.55F);
            case SLAM -> new AttackPose(1, .62F, 0, .42F, -.80F, -.30F, .06F, -.80F, .30F, -.06F, .30F);
            case CHARGE -> new AttackPose(1, .60F, -.45F, -.45F, -1.35F, -.75F, .10F, .95F, 0, -.35F, 0);
        };
    }
    private AttackPose scaled(float part, float shake) {
        return new AttackPose(Math.min(1, part * 1.25F), lean * part, twist * part, nod * part + shake, rightX * part + shake, rightY * part, rightZ * part, leftX * part - shake, leftY * part, leftZ * part, stride * part);
    }
    AttackPose to(AttackPose next, float t) {
        return new AttackPose(mix(amount, next.amount, t), mix(lean, next.lean, t), mix(twist, next.twist, t), mix(nod, next.nod, t), mix(rightX, next.rightX, t), mix(rightY, next.rightY, t), mix(rightZ, next.rightZ, t),
                mix(leftX, next.leftX, t), mix(leftY, next.leftY, t), mix(leftZ, next.leftZ, t), mix(stride, next.stride, t));
    }
    private static float mix(float from, float to, float t) { return from + (to - from) * t; }
    private static float clamp(float t) { return Math.max(0, Math.min(1, t)); }
    private static float out(float t) { t = 1 - clamp(t); return 1 - t * t * t; }
    private static float snap(float t) { t = clamp(t); return t * t * (3 - 2 * t) * .4F + t * t * .6F; }
    static float smooth(float t) { t = clamp(t); return t * t * (3 - 2 * t); }
}
