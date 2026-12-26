package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * Throws the body of a lunging enemy down its lane: out within two ticks, so that it arrives together with the blow, four ticks
 * at the end of its reach, right in front of whoever it struck, then back in three heavy steps, most of the way with the first. The server leaves the attacker where it stands and tests the hit from there. This client only
 * moves its own copy, so picture, shadow and the box under the crosshair stay in one place, and it always returns to where the
 * server has it. Nothing is sent, and nothing about the hit depends on it.
 */
public final class LungeDash {
    static final int OUT = 2, HOLD = 4, BACK = 11;
    /** Ticks after which the body goes back although no outcome was heard. */
    private static final int PATIENCE = 14, GHOST = 6;
    /** It stops an arm and a blade in front of whoever it reaches, close enough to touch and far enough to be seen whole. */
    static final double GAP = 1.75, FARTHEST = 3;
    /** A raised shield keeps it this much farther off, so that sparks and rim are seen in front of it. */
    private static final double SHIELD = .5;
    /** Blocks a tick it follows someone whom its blow has pushed away. */
    private static final double FOLLOW = .45;
    /** How much of the way back is done after each step. Its place is the server's again as early as before, only the last of it is slow. */
    private static final double[] STEPS = {0, .56, .84, 1};
    /** Share of the lane it covers when nobody stands in it. */
    private static final double FREE = .55;

    private static final class Dash {
        final CombatCue cue; final Vec3 home, way; final int start; double far, share, from, lift; int stepped; int landed = -1, back = -1;
        Dash(CombatCue cue, Vec3 home, int start) { this.cue = cue; this.home = home; this.start = start; way = new Vec3(cue.effect.facingX(), 0, cue.effect.facingZ()); }
    }
    private static final Map<Integer, Dash> DASHES = new HashMap<>();

    static void clear() { DASHES.clear(); }
    /** After the entities have moved: the way from their last place to this one is what gets drawn. */
    static void tick(ClientLevel level, int clock) {
        for (var cue : CombatEffectsClient.CUES.values()) {
            if (cue.mode != CombatCue.Mode.WINDUP || cue.boss() || cue.effect.zone().shape() != AttackZone.Shape.LANE || !cue.due(clock, OUT)) { continue; }
            if (level.getEntity(cue.effect.entity()) instanceof DungeonEnemy enemy && enemy.isAlive()) { DASHES.computeIfAbsent(enemy.getId(), id -> new Dash(cue, served(enemy), clock)); }
        }
        DASHES.entrySet().removeIf(entry -> { var body = level.getEntity(entry.getKey()); return !(body instanceof DungeonEnemy enemy) || !enemy.isAlive() || over(level, enemy, entry.getValue(), clock); });
    }
    private static boolean over(ClientLevel level, DungeonEnemy body, Dash dash, int clock) {
        // The server has moved it itself: that place wins.
        if (served(body).distanceToSqr(dash.home) > .01) { return true; }
        int age = clock - dash.start + 1; var mode = dash.cue.mode;
        if (dash.back < 0) {
            // A shield stops it just as a body does.
            boolean struck = mode == CombatCue.Mode.IMPACT || mode == CombatCue.Mode.BLOCK; if (struck && dash.landed < 0) { dash.landed = clock; }
            boolean done = dash.landed >= 0 && clock - Math.max(dash.landed, dash.start + OUT - 1) > HOLD, called = !struck && mode != CombatCue.Mode.WINDUP;
            if (done || called || age > PATIENCE) { dash.back = clock; dash.from = dash.share; }
        }
        if (dash.back < 0) { if (age <= OUT) { dash.far = reach(level, body, dash); } else if (dash.landed >= 0) { dash.far = Mth.clamp(reach(level, body, dash), dash.far, dash.far + FOLLOW); } dash.share = out(age); } else {
            dash.share = dash.from * (1 - back(clock - dash.back + 1));
            // It walks back. The game moves legs only for what it moves itself.
            if (dash.far > .5 && dash.share > .02) { body.walkAnimation.setSpeed(.34F); }
            // Every step comes down in dust.
            int step = (int) ((clock - dash.back + 1) / (double) BACK * (STEPS.length - 1) + .35); if (dash.far > .5 && step > dash.stepped && step < STEPS.length) { dash.stepped = step; CombatEffectsClient.tread(level, dash.cue, dash.far * dash.share, step == 1 ? 1 : .6); }
        }
        // The blow throws whoever it hits off the ground. In their own eyes the body that struck them goes up with them, as after a charge, or it would drop out of the picture.
        double rise = dash.back < 0 && dash.landed >= 0 ? risen(dash) : 0; dash.lift = rise > 0 ? rise : dash.lift * .5;
        var at = dash.home.add(dash.way.scale(dash.far * dash.share)); body.setPos(at.x, at.y + (dash.lift < .01 ? 0 : dash.lift), at.z); return dash.back >= 0 && dash.share <= 0;
    }
    private static double risen(Dash dash) {
        var client = Minecraft.getInstance(); var player = client.player; if (player == null || player.hurtTime <= 0 || !client.options.getCameraType().isFirstPerson() || Math.abs(player.getY() - dash.home.y) > 2.5) { return 0; }
        double[] at = CombatEffectsClient.local(dash.cue.effect, player.position()); return dash.cue.effect.zone().distance(at[0], at[1]) < .7 ? Mth.clamp((player.getY() - dash.home.y) * .85, 0, 1.4) : 0;
    }
    /** Share of the dash that is done after this many ticks. */
    static double out(int age) { return age <= 0 ? 0 : age >= OUT ? 1 : .42; }
    static double back(int age) {
        double at = Mth.clamp(age / (double) BACK, 0, 1) * (STEPS.length - 1); int step = Math.min(STEPS.length - 2, (int) at); return Mth.lerp(Mth.smoothstep(Mth.clamp((at - step) / .75, 0, 1)), STEPS[step], STEPS[step + 1]);
    }
    /** Where the last word of the server has it. */
    private static Vec3 served(Entity body) { return body.getPositionCodec().decode(0, 0, 0); }
    private static double reach(ClientLevel level, Entity body, Dash dash) {
        var zone = dash.cue.effect.zone(); double far = Double.MAX_VALUE;
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || Math.abs(player.getY() - dash.home.y) > 2.5) { continue; }
            double[] at = CombatEffectsClient.local(dash.cue.effect, player.position()); if (zone.distance(at[0], at[1]) < .4) { far = Math.min(far, at[1] - GAP - (player.isBlocking() ? SHIELD : 0)); }
        }
        far = Mth.clamp(far == Double.MAX_VALUE ? zone.extent() * FREE : far, 0, FARTHEST); double free = 0; var box = body.getDimensions(body.getPose()).makeBoundingBox(dash.home);
        // Never into a wall, never out over an edge.
        while (free < far) { double next = Math.min(far, free + .25); var there = box.move(dash.way.scale(next)); if (!level.noCollision(body, there) || level.noCollision(body, there.move(0, -.6, 0))) { break; } free = next; }
        return free;
    }
    /** How far along its lane the body comes to a stop; NaN when it is not on its way. */
    static double reached(int entity) { var dash = DASHES.get(entity); return dash == null ? Double.NaN : dash.far; }

    /** What the body leaves behind on its way out. @param offset from where the body is drawn now */
    public record Ghost(Vec3 offset, float alpha) {}
    /** Null for everyone who is not in the middle of a lunge. */
    public static Ghost ghost(Entity body, float partial) {
        var dash = DASHES.get(body.getId()); if (dash == null || dash.far < .5) { return null; } float age = CombatEffectsClient.clock - dash.start + partial, left = 1 - age / GHOST; if (left <= 0) { return null; }
        return new Ghost(dash.home.add(dash.way.scale(dash.far * .28)).subtract(body.getPosition(partial)), .55F * left * Math.min(1, age * 1.5F));
    }
    private LungeDash() {}
}
