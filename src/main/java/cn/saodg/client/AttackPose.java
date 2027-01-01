package cn.saodg.client;

/**
 * Body language of a dungeon enemy: raise and hold through the windup, strike when it lands, hang open while recovering,
 * reel when broken. Angles are radians in the humanoid model's own axes; {@link #amount} blends over the vanilla pose.
 */
record AttackPose(float amount, float lean, float twist, float nod, float rightX, float rightY, float rightZ, float leftX, float leftY, float leftZ, float stride, Stance stance) {
    private AttackPose(float amount, float lean, float twist, float nod, float rightX, float rightY, float rightZ,
                       float leftX, float leftY, float leftZ, float stride) {
        this(amount, lean, twist, nod, rightX, rightY, rightZ, leftX, leftY, leftZ, stride, Stance.NONE);
    }

    /** Model pixels. Shift the hips across the planted left foot, then step through with the right. */
    record Stance(float weight, float across, float forward, float drop, float spread, float step, float lift) {
        static final Stance NONE = new Stance(0, 0, 0, 0, 0, 0, 0);

        Stance to(Stance next, float t) {
            if (this == next) { return this; }
            return new Stance(mix(weight, next.weight, t), mix(across, next.across, t), mix(forward, next.forward, t),
                    mix(drop, next.drop, t), mix(spread, next.spread, t), mix(step, next.step, t), mix(lift, next.lift, t));
        }

        /** Aim each rigid leg at its sole after undoing the pitch of the torso about the hips. */
        Leg leg(boolean right, float lean) {
            float x = (right ? -spread : spread) - across;
            float z = (right ? step : -2 * weight) - forward;
            // Project the half-width and depth of the 4x4 sole onto world down. Shortening the leg
            // changes both angles, so aim again with the new corner height while keeping x and z fixed.
            double level = 12 - drop - (right ? lift : 0), down = level;
            double c = Math.cos(lean), s = Math.sin(lean);
            for (int i = 0; i < 5; i++) {
                double y = down * c - z * s, back = -z * c - down * s;
                double across = Math.sqrt(x * x + y * y), length = Math.sqrt(across * across + back * back);
                down = level - 2 * (Math.abs(c * x / across) + Math.abs((c * y * back / across + s * across) / length));
            }
            double y = down * c - z * s;
            double back = -z * c - down * s;
            return new Leg((float) Math.atan2(back, Math.hypot(x, y)), (float) Math.atan2(-x, y),
                    (float) Math.sqrt(x * x + z * z + down * down) / 12);
        }
    }
    record Leg(float pitch, float roll, float length) {}
    enum Move { REST, WINDUP, STRIKE, RECOVER, REEL, /** The weapon bounced off a guard. */ RECOIL }
    /** Attacks a pose exists for. The first three match the roles of ordinary enemies, the rest the boss' attack kinds. */
    enum Kind { SWEEP, THRUST, CAST, CLEAVE, SLAM, CHARGE }
    static final AttackPose NONE = new AttackPose(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    /** Arms down, open to a counter attack. */
    private static final AttackPose OPEN = new AttackPose(1, .16F, 0, .38F, -.12F, 0, .10F, -.05F, 0, -.10F, .10F), REELING = new AttackPose(1, -.34F, .18F, -.55F, -.75F, .25F, 1.05F, -.55F, -.2F, -1.15F, -.35F),
            BOUNCED = new AttackPose(1, -.24F, .42F, -.22F, -2.25F, .30F, .62F, -.35F, -.1F, -.62F, -.40F);
    /** The weapon of a lunge hangs low in front while the body walks back, heavily, one step at a time. It begins with the first step, see LungeDash. */
    private static final AttackPose DRAGGED = new AttackPose(1, .30F, .34F, .40F, -.46F, -.30F, .14F, -.30F, .12F, -.34F, .22F);
    private static final float LET_GO = 7, DRAG_TICKS = 11;
    /** A cast that has gone off leaves its caster reeling from it, arms hanging wide; it is slow to find its feet. */
    private static final AttackPose SPENT = new AttackPose(1, -.24F, .34F, .34F, -.30F, .20F, .78F, -.20F, -.15F, -.84F, .46F);
    private static final float DRAW_DOWN = 3.2F, SPENT_AT = DRAW_DOWN + 1, SPENT_TICKS = 9;
    /** A charge comes to rest with both feet dug in, thrown back against its own weight, one hand on the floor and the head already round to whoever it passed. */
    private static final AttackPose BRAKED = new AttackPose(1, -.30F, .82F, .30F, .35F, .10F, .95F, -.75F, -.2F, -.70F, .78F);
    private static final float BRAKE_AT = 5, BRAKE_TICKS = 7;
    static final float RAISE_TICKS = 7, STRIKE_TICKS = 2.2F, HOLD_TICKS = 6, SETTLE_TICKS = 9, REEL_TICKS = 13, RECOIL_TICKS = 11;

    /** @param age ticks in this move  @param tension how close the windup is to landing, 0 to 1 */
    static AttackPose of(Kind kind, Move move, float age, float tension, float time) {
        return switch (move) {
            case REST -> NONE;
            case WINDUP -> {
                // Up quickly so the threat is seen at once, then a slow draw that never quite stops, with a tremor near the end.
                // Just before it lets go it coils once more, further than it has been: that is the "now" a player reads.
                float raised = out(age / RAISE_TICKS) * .88F + .12F * tension + COIL * coil(tension), shake = tension * tension * .035F * (float) Math.sin(time * 2.4F);
                if (kind == Kind.SWEEP) {
                    yield drawSweep(tension).scaled(out(age / RAISE_TICKS), 0);
                }
                if (kind == Kind.CLEAVE) {
                    // The off hand closes over the chest, clear of the face and the guard prompt.
                    float load = .18F * smooth(tension / .63F) + .82F * smooth((tension - .63F) / .26F);
                    var guard = new AttackPose(1, -.04F, .51F, .08F, -2.10F, .47F, -.44F, -1.43F, .18F, -.15F, .30F,
                            new Stance(1, 0, 0, .45F, 1.35F, 1, 0));
                    yield guard.to(windup(kind), load).scaled(out(age / RAISE_TICKS), shake * (1 - load));
                }
                yield windup(kind).scaled(raised, shake);
            }
            // What a body does with the weight of its own blow: a lunge walks home with its weapon low, a caster staggers, a charge has to stop itself.
            case STRIKE -> kind == Kind.THRUST && age >= LET_GO ? age < LET_GO + DRAG_TICKS ? strike(kind).to(DRAGGED, smooth((age - LET_GO) / 3.2F)).heavy(step(age - LET_GO)) : DRAGGED.to(OPEN, smooth((age - LET_GO - DRAG_TICKS) / 5))
                    : kind == Kind.CAST && age >= SPENT_AT ? age < SPENT_AT + SPENT_TICKS ? strike(kind).to(SPENT, out((age - SPENT_AT) / 2.6F)).heavy(.5F * (float) Math.sin((age - SPENT_AT) * .9F)) : SPENT.heavy(.5F * (float) Math.sin(SPENT_TICKS * .9F)).to(OPEN, smooth((age - SPENT_AT - SPENT_TICKS) / 6))
                    : kind == Kind.CHARGE && age >= BRAKE_AT ? age < BRAKE_AT + BRAKE_TICKS ? strike(kind).to(BRAKED, out((age - BRAKE_AT) / 2.4F)) : BRAKED.to(OPEN, smooth((age - BRAKE_AT - BRAKE_TICKS) / 7))
                    : kind == Kind.CLEAVE || kind == Kind.SWEEP ? cut(kind, age, 0)
                    : age < swing(kind) ? windup(kind).scaled(1 + COIL, 0).to(strike(kind), snap(age / swing(kind))) : age < STRIKE_TICKS + HOLD_TICKS ? strike(kind) : strike(kind).to(OPEN, smooth((age - STRIKE_TICKS - HOLD_TICKS) / SETTLE_TICKS));
            case RECOVER -> OPEN.scaled(1, .03F * (float) Math.sin(time * .22F));
            case RECOIL -> { float t = age / RECOIL_TICKS; var thrown = strike(kind).to(BOUNCED, heavy(kind) ? .55F : 1); yield t < .2F ? strike(kind).to(thrown, out(t / .2F)) : thrown.to(OPEN, smooth((t - .2F) / .8F)); }
            case REEL -> { float t = age / REEL_TICKS; yield t < .22F ? NONE.to(REELING, out(t / .22F)) : REELING.to(OPEN, smooth((t - .22F) / .78F)); }
        };
    }
    /** Ease out of cover over a breath, or yield quickly to real movement or a blow. */
    static float guardStep(float current, float warning, boolean planted) {
        float speed = !planted ? .25F : warning == 0 ? 1F / 29 : .12F;
        return current + Math.max(-speed, Math.min(speed, warning - current));
    }

    /** Weight moves off the exposed shoulder. The high arm shields the face, the other stays below the ribs. */
    static AttackPose guard(float warning) {
        if (warning == 0) { return NONE; }
        float load = Math.abs(warning);
        float side = Math.signum(warning);
        float feet = smooth(load / .65F);
        float turn = smooth((load - .20F) / .72F);
        float tuck = smooth((load - .52F) / .48F);
        var stance = new Stance(feet, side * (1.75F * turn + .50F * tuck), -.85F * turn,
                .58F * turn + 1.85F * tuck, 2.1F * feet, 1.85F * feet, 0);
        float high = -1.52F - .87F * tuck;
        float low = -.75F - .31F * turn;
        float reach = -.10F - .28F * tuck;
        return new AttackPose(smooth(load / .52F), .12F * turn + .29F * tuck, -.69F * turn * side, .30F * tuck,
                side > 0 ? high : low, side > 0 ? reach : .25F, .28F,
                side < 0 ? high : low, side < 0 ? -reach : -.25F, -.28F, 0, stance);
    }

    /** A sword caught in the opening after a sweep turns the chest, then the rear boot catches the weight. */
    static final int COUNTER_TICKS = 25;

    AttackPose counter(float age, float side) {
        if (age <= 0 || age >= COUNTER_TICKS) { return this; }
        float step = smooth((age - .6F) / 4);
        float sink = smooth((age - 3.6F) / 4);
        float rise = smooth((age - 8) / 10);
        float collect = smooth((age - 13) / 5);
        var stance = new Stance(1, side * (1.4F - 2.8F * step + 1.6F * rise),
                -2.4F * step + 2 * rise, .5F + 1.8F * sink - 1.9F * rise, 1.65F,
                -4.6F * step + 5.6F * collect, 5 * step * (1 - step) + 3 * collect * (1 - collect));
        var struck = new AttackPose(1, -.43F, side * .85F, -.40F, -.82F, .23F, .82F, -.09F, -.20F, -.43F, 0, stance);
        var low = new AttackPose(1, .51F, side * -.43F, .43F, .52F, .13F, .31F, -1.05F, -.16F, -.29F, 0, stance);
        var guard = new AttackPose(1, .13F, side * -.23F, -.13F, -1.18F, -.16F, .26F, -1.74F, .15F, -.25F, 0, stance);
        var reaction = struck.to(low, smooth((age - 1.5F) / 6.7F)).to(guard, rise);
        float weight = smooth(age / 1.45F) * (1 - smooth((age - 18) / (COUNTER_TICKS - 18)));
        return blendCounter(reaction, weight);
    }

    /** The point drives the Sentinel straight back. It catches its weight on one heel before covering its chest. */
    static final int DRIVE_TICKS = 15;

    AttackPose drivenBack(float age, float side) {
        if (age <= 0 || age >= DRIVE_TICKS) { return this; }
        float step = smooth((age - .75F) / 3.6F);
        float catchWeight = smooth((age - 2.8F) / 3.6F);
        float rise = smooth((age - 6.6F) / 4.6F);
        float collect = smooth((age - 7.6F) / 3.4F);
        var feet = new Stance(1, side * (.65F - 1.65F * step + .85F * rise),
                -2.7F * step + 2.35F * rise, .40F + 1.85F * catchWeight - 1.95F * rise, 1.85F,
                -4.85F * step + 5.85F * collect, 4.8F * step * (1 - step) + 3.2F * collect * (1 - collect));
        var hit = new AttackPose(1, -.43F, side * .73F, -.38F, -.76F, .13F, .97F, -.24F, -.27F, -.72F, 0, feet);
        var low = new AttackPose(1, .40F, side * -.42F, .42F, .36F, .16F, .52F, -1.16F, -.27F, -.19F, 0, feet);
        var guard = new AttackPose(1, .09F, side * -.16F, -.11F, -1.50F, -.05F, .21F, -1.76F, .22F, -.23F, 0, feet);
        var reaction = hit.to(low, smooth((age - 2) / 4.6F)).to(guard, rise);
        return blendCounter(reaction, smooth(age / 1.55F) * (1 - smooth((age - 11) / (DRIVE_TICKS - 11))));
    }

    private AttackPose blendCounter(AttackPose reaction, float weight) {
        if (weight <= 0) { return this; }
        if (weight >= 1) { return reaction; }
        // The model blends the arms with vanilla using amount. Avoid fading them twice on the way out.
        float strength = mix(amount, 1, weight);
        var upper = to(reaction, weight / strength);
        return new AttackPose(strength, mix(lean, reaction.lean, weight), upper.twist, upper.nod,
                upper.rightX, upper.rightY, upper.rightZ, upper.leftX, upper.leftY, upper.leftZ,
                upper.stride, stance.to(reaction.stance, weight));
    }

    /** Load the back leg first. The shoulders follow the hips, then the lead foot tucks in for the step. */
    private static AttackPose drawSweep(float tension) {
        var guard = new AttackPose(1, .14F, .18F, -.03F, -1.90F, .23F, -.24F, -1.38F, .22F, -.18F, .24F,
                new Stance(1, -.25F, .45F, .36F, 1.65F, 1.4F, 0));
        var ready = windup(Kind.SWEEP);
        float shift = smooth((tension - .10F) / .68F);
        float turn = smooth((tension - .205F) / .695F);
        float draw = smooth((tension - .385F) / .515F);
        float step = smooth((tension - .39F) / .48F);
        var hips = guard.stance.to(ready.stance, shift);
        var feet = guard.stance.to(ready.stance, step);
        var stance = new Stance(1, hips.across, hips.forward, hips.drop, feet.spread, feet.step,
                feet.lift + .65F * 4 * step * (1 - step));
        var shoulders = guard.to(ready, turn);
        // Rock away from the target before folding forward over the loaded leg.
        float lean = shoulders.lean - .24F * 4 * turn * (1 - turn);
        // Gather both arms as the hips settle. Let them fall back to the
        // low sweep line before the warning turns into the strike.
        float gather = smooth((tension - .54F) / .18F) * smooth((.90F - tension) / .18F);
        return new AttackPose(1, lean, shoulders.twist, shoulders.nod,
                mix(guard.rightX, ready.rightX, draw) - .40F * gather, shoulders.rightY, shoulders.rightZ,
                mix(guard.leftX, ready.leftX, draw) - .31F * gather, shoulders.leftY, shoulders.leftZ, shoulders.stride, stance);
    }

    /** Only a live warning can start the shoulder turn. Its wrist stays behind the weight. */
    static float lead(Kind kind, float tension) {
        if (kind != Kind.SWEEP && kind != Kind.CLEAVE) { return 0; }
        boolean cleave = kind == Kind.CLEAVE;
        float u = clamp((tension - (cleave ? .74F : .77F)) / .16F);
        return (cleave ? .27F : .31F) * u * u;
    }

    /** Ease out of the draw, carry that much motion into release, then meet the original plant and follow-through. */
    static AttackPose onCue(Kind kind, Move move, float age, float tension, float time, float lead) {
        if (lead > 0 && (kind == Kind.SWEEP || kind == Kind.CLEAVE)) {
            if (move == Move.WINDUP) {
                var draw = of(kind, move, age, tension, time);
                return draw.to(cut(kind, 0, lead), smooth(lead / .14F));
            }
            if (move == Move.STRIKE && age < swing(kind)) { return cut(kind, age, lead); }
        }
        return of(kind, move, age, tension, time);
    }

    /** A cleave starts a tick sooner. The foot plants before the shoulders finish turning. */
    private static AttackPose cut(Kind kind, float age, float lead) {
        boolean cleave = kind == Kind.CLEAVE;
        float after = age - swing(kind);
        var land = strike(kind);
        if (after < 0) {
            float t = age / swing(kind);
            var ready = windup(kind);
            // The loaded shoulder is already in motion when the attack changes state.
            float remain = 1 - t;
            float carry = lead * remain * (1 - t * remain * remain * remain);
            float shoulder = t + carry;
            float wrist = t + .64F * carry;
            float turn = smooth(shoulder), plant = smooth(shoulder / .74F);
            var swing = ready.to(land, cleave ? smooth(wrist) : snap(wrist));
            var hips = ready.stance.to(land.stance, turn);
            float lift = 4 * plant * (1 - plant);
            var step = new Stance(1, hips.across, hips.forward, hips.drop - .55F * lift, hips.spread,
                    mix(ready.stance.step, land.stance.step, plant), mix(ready.stance.lift, 0, plant) + 1.25F * lift);
            return new AttackPose(1, mix(ready.lean, land.lean, turn), mix(ready.twist, land.twist, turn), swing.nod,
                    swing.rightX, swing.rightY, swing.rightZ, swing.leftX, swing.leftY, swing.leftZ, swing.stride, step);
        }
        if (cleave) {
            // Carry the hips over the planted boot and let the shoulders rebound before standing up.
            float press = smooth(after / 1.05F) * (1 - .13F * smooth((after - 1.05F) / 1.5F))
                    * (1 - smooth((after - 2.8F) / 2.8F));
            var feet = land.stance;
            var braced = new Stance(1, feet.across - .25F * press, feet.forward + .68F * press,
                    feet.drop + .74F * press, feet.spread, feet.step, 0);
            return land.heavy(1.58F * press, braced).to(OPEN, smooth((after - 5) / SETTLE_TICKS));
        }
        return land.to(OPEN, smooth((after - 2.4F) / 6));
    }
    /** Ticks between letting go and landing. A caster has to pull its light down out of the air, which takes longer than a swing. */
    static float swing(Kind kind) { return kind == Kind.CAST ? DRAW_DOWN : kind == Kind.CLEAVE ? STRIKE_TICKS + 1 : STRIKE_TICKS; }
    /** Ticks after which a body that has struck may stand as if nothing had happened. */
    static float lasting(Kind kind) { return switch (kind) { case THRUST -> LET_GO + DRAG_TICKS; case CAST -> SPENT_AT + SPENT_TICKS; case CHARGE -> BRAKE_AT + BRAKE_TICKS; default -> STRIKE_TICKS + HOLD_TICKS; }; }
    /** How far it sinks into each of the three steps of a way back, 0 to 1. */
    private static float step(float age) { return age <= 0 || age >= DRAG_TICKS ? 0 : (float) Math.abs(Math.sin(Math.PI * 3 * age / DRAG_TICKS)) * (1 - .5F * age / DRAG_TICKS); }
    /** The same pose under more weight: the back bends, the head and the arm that struck go down with it. */
    private AttackPose heavy(float by) { return heavy(by, stance); }
    private AttackPose heavy(float by, Stance stance) { return new AttackPose(amount, lean + .10F * by, twist, nod + .10F * by, rightX + .10F * by, rightY, rightZ, leftX, leftY, leftZ, stride, stance); }
    /** Lower the striking shoulder as the cleave rolls over the front foot. */
    float bank() { return .22F * stance.weight * smooth((lean - .34F) / .30F); }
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
    /**
     * Before a charge one foot is lifted forward and dragged back over the floor, three times, and the body goes down with it each
     * time. The third stroke is the one it leaves with. Angle of the right leg; back is positive.
     * @param due ticks until it lets go, see CombatEffectsClient.running
     */
    static float scrape(float due, float strokes, float stroke) {
        if (!(due > 0 && due < strokes * stroke)) { return 0; } float t = 1 - due % stroke / stroke, begun = clamp((strokes * stroke - due) / 2);
        return begun * (t < .45F ? mix(.70F, -.75F, smooth(t / .45F)) : mix(-.75F, .70F, smooth((t - .45F) / .42F)));
    }
    /** How far the body goes down with each stroke of {@link #scrape}. */
    static float dip(float due, float strokes, float stroke) {
        if (!(due > 0 && due < strokes * stroke)) { return 0; } float t = 1 - due % stroke / stroke; return (due < stroke ? .11F : .07F) * smooth((t - .30F) / .35F) * (due < stroke ? 1 : 1 - smooth((t - .80F) / .2F));
    }
    /** A boss gives way less. */
    private static boolean heavy(Kind kind) { return kind == Kind.CLEAVE || kind == Kind.SLAM || kind == Kind.CHARGE; }
    private static AttackPose windup(Kind kind) {
        return switch (kind) {
            case SWEEP -> new AttackPose(1, .24F, 1.55F, .12F, -1.06F, .68F, .19F, -.74F, .62F, -.39F, .56F,
                    new Stance(1, 2.38F, -2.20F, 2.40F, 3.25F, -3.45F, .72F));
            case THRUST -> new AttackPose(1, -.05F, .95F, .02F, .55F, .10F, .22F, -1.50F, -.20F, 0, .42F);
            case CAST -> new AttackPose(1, -.10F, 0, -.42F, -2.70F, 0, -.46F, -2.70F, 0, .46F, .08F);
            case CLEAVE -> new AttackPose(1, -.26F, 1.19F, .06F, -2.80F, .47F, -.50F, -.78F, .55F, -.15F, .43F,
                    new Stance(1, 1.48F, -1.85F, 1.24F, 2.45F, -2.5F, 1.05F));
            case SLAM -> new AttackPose(1, -.24F, 0, -.36F, -2.95F, -.10F, -.16F, -2.95F, .10F, .16F, .22F);
            case CHARGE -> new AttackPose(1, .42F, .35F, -.30F, .95F, 0, .30F, .95F, 0, -.30F, .62F);
        };
    }
    private static AttackPose strike(Kind kind) {
        return switch (kind) {
            case SWEEP -> new AttackPose(1, .32F, -.99F, .06F, -1.36F, -.95F, -.10F, .60F, .20F, -.48F, -.45F,
                    new Stance(1, -1.7F, 1.48F, 1.65F, 3.25F, 4.6F, 0));
            case THRUST -> new AttackPose(1, .30F, -.55F, -.05F, -1.92F, -.05F, 0, .60F, .10F, -.25F, -.62F);
            case CAST -> new AttackPose(1, .26F, 0, .30F, -.95F, -.35F, .25F, -.95F, .35F, -.25F, -.22F);
            case CLEAVE -> new AttackPose(1, .50F, -1.05F, .13F, -1.16F, -.99F, -.15F, -.18F, -.10F, -.22F, -.55F,
                    new Stance(1, -1.23F, 2.3F, 1.18F, 2.45F, 5.55F, 0));
            case SLAM -> new AttackPose(1, .62F, 0, .42F, -.80F, -.30F, .06F, -.80F, .30F, -.06F, .30F);
            case CHARGE -> new AttackPose(1, .60F, -.45F, -.45F, -1.35F, -.75F, .10F, .95F, 0, -.35F, 0);
        };
    }
    private AttackPose scaled(float part, float shake) {
        return new AttackPose(Math.min(1, part * 1.25F), lean * part, twist * part, nod * part + shake, rightX * part + shake, rightY * part, rightZ * part, leftX * part - shake, leftY * part, leftZ * part, stride * part, Stance.NONE.to(stance, part));
    }
    AttackPose to(AttackPose next, float t) {
        return new AttackPose(mix(amount, next.amount, t), mix(lean, next.lean, t), mix(twist, next.twist, t), mix(nod, next.nod, t), mix(rightX, next.rightX, t), mix(rightY, next.rightY, t), mix(rightZ, next.rightZ, t),
                mix(leftX, next.leftX, t), mix(leftY, next.leftY, t), mix(leftZ, next.leftZ, t), mix(stride, next.stride, t), stance.to(next.stance, t));
    }
    private static float mix(float from, float to, float t) { return from + (to - from) * t; }
    private static float clamp(float t) { return Math.max(0, Math.min(1, t)); }
    private static float out(float t) { t = 1 - clamp(t); return 1 - t * t * t; }
    private static float snap(float t) { t = clamp(t); return t * t * (3 - 2 * t) * .4F + t * t * .6F; }
    static float smooth(float t) { t = clamp(t); return t * t * (3 - 2 * t); }
}
