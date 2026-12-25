package cn.saodg.client.combat;

import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Draws a charging boss where the server has it in this very tick. The game eases a body towards the last place it was told, about
 * three ticks behind, so the damage used to arrive before the shoulder did. Both sides know the run, see
 * {@link SentinelCharge#covered}, so this client places its own copy along it, and lets it stop dead for two ticks at whoever was
 * hit. The server still moves the boss and still decides every hit; nothing is sent, and afterwards its place is the server's again.
 */
final class ChargeRun {
    /** Ticks the body digs in before it lets go, and ticks its shoulder stays on whoever it has struck. */
    static final int DIG = 3, HOLD = 2;
    /** Ticks it waits in front of someone in the lane for the server's word on whether they were hit. That word comes a moment after the run says so. */
    static final int VERDICT = 2;
    /** Blocks a tick at most while it makes up for the time it stood still, and how far beside someone it has struck it goes past. */
    private static final double CATCH = 2.2, BESIDE = 1.1;
    /**
     * How close the middle of the body comes to a player before the hit is decided. It leans so far forward that head and shoulder
     * are a block and a half ahead of its feet: from here they fill the view without the camera ending up inside them.
     */
    static final double GAP = 1.85;
    /** How far beside the lane the air of a charge is still felt, and how long to wait for the server's last word on where it stopped. */
    private static final double WAKE = 2.2;
    private static final int PATIENCE = 8;

    /** Someone the charge ran into. @param side where they are thrown, -1 or 1  @param own whether {@code at} is a place in this player's own view, measured from the eye */
    record Hit(Vec3 at, int clock, int side, boolean own) {}
    /** This player's view, just missed. @param along how far down the lane they stood */
    record Miss(double side, double along, double height, int clock) {}
    private static final class Run {
        final CombatCue cue; final Map<Integer, Integer> passed = new HashMap<>(); final Set<Integer> judged = new HashSet<>(); double at, struck, aside, grip; int held = Integer.MIN_VALUE / 2, side, victim = -1;
        Run(CombatCue cue) { this.cue = cue; }
    }
    private static final Map<Integer, Run> RUNS = new HashMap<>();

    static void clear() { RUNS.clear(); }
    /** After the entities have moved: the way from their last place to this one is what gets drawn. */
    static void tick(ClientLevel level, int clock) {
        for (var cue : CombatEffectsClient.CUES.values()) {
            if (cue.mode == CombatCue.Mode.DASH && cue.age(clock, 0) <= cue.length() && level.getEntity(cue.effect.entity()) instanceof DungeonEnemy enemy && enemy.isAlive()) { RUNS.computeIfAbsent(enemy.getId(), id -> new Run(cue)); }
        }
        RUNS.entrySet().removeIf(entry -> !(level.getEntity(entry.getKey()) instanceof DungeonEnemy body) || !body.isAlive() || over(level, body, entry.getValue(), clock));
    }
    private static boolean over(ClientLevel level, DungeonEnemy body, Run run, int clock) {
        var cue = run.cue; var effect = cue.effect; double extent = effect.zone().extent(); int age = Math.round(cue.age(clock, 0)); var served = body.getPositionCodec().decode(0, 0, 0);
        boolean arrived = age >= cue.length() && (served.distanceToSqr(effect.point(0, extent)) < .1 || age > cue.length() + PATIENCE);
        // Stopped short, or there: from here the game's own easing takes it to where the server has it.
        if (cue.mode != CombatCue.Mode.DASH || arrived && clock - run.held >= HOLD) { body.lerpTo(served.x, served.y, served.z, body.getYRot(), body.getXRot(), 3, false); return true; }
        double reached = way(extent, age, cue.length()), next = way(extent, age + 1, cue.length());
        for (Player player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || Math.abs(player.getY() - effect.origin().y) > 2.5) { continue; }
            double[] at = CombatEffectsClient.local(effect, player.position()); boolean lane = Math.abs(at[0]) <= effect.zone().width(); if (at[1] < 0 || at[1] > extent || run.judged.contains(player.getId())) { continue; }
            // Whether this one is hit is only known once the server's body has passed their place, and only told a little later.
            if (at[1] > reached + 1.0E-3) { if (lane) { next = Math.max(run.at, Math.min(next, towards(Math.min(at[1], way(extent, age + 1, cue.length())), at[1]))); } continue; }
            boolean own = player == Minecraft.getInstance().player;
            // The player's own hits come through struck; everybody else's show in their hurt time.
            if (lane) {
                if (!own && player.hurtTime > 0 && player.hurtTime >= player.hurtDuration - 1) { stop(run, player, at, clock, null); }
                else if (clock - run.passed.computeIfAbsent(player.getId(), id -> clock) < VERDICT) { next = Math.max(run.at, Math.min(next, at[1] - GAP)); }
                else { run.judged.add(player.getId()); }
                continue;
            }
            run.judged.add(player.getId());
            if (own && Math.abs(at[0]) < effect.zone().width() + WAKE) { cue.miss = new Miss(at[0], at[1], player.getEyeY() - effect.origin().y, clock); CombatEffectsClient.brushed(effect, at[0]); }
        }
        if (clock - run.held < HOLD && level.getEntity(run.victim) instanceof Player victim) {
            // The blow already pushes them. The shoulder stays on them, or it would slide out of their view while the picture stands.
            double[] pushed = CombatEffectsClient.local(effect, victim.position()); run.at = Math.max(0, pushed[1] - GAP); run.struck = pushed[1]; run.aside = pushed[0] + run.grip;
        } else { run.at = Math.max(run.at, Math.min(next, run.at + CATCH)); run.aside *= .6; }
        var at = effect.point(run.aside + run.side * BESIDE * Math.max(0, 1 - Math.pow((run.at - run.struck) / GAP, 2)), run.at); body.setPos(at.x, effect.origin().y, at.z); return false;
    }
    /** This player was hit. Called before {@link #tick}, so that the body already stands still in the first picture of it. */
    static void struck(CombatCue cue, Player player, int clock) {
        // Where they stood before the push of this very blow, which the picture between the two ticks still starts from.
        double[] at = CombatEffectsClient.local(cue.effect, new Vec3(player.xo, player.yo, player.zo)); var run = RUNS.get(cue.effect.entity());
        stop(run == null || run.cue != cue ? new Run(cue) : run, player, at, clock, CombatEffectsClient.seen(.36, -.07, 0));
    }
    /** @param view where the blow is seen from inside, between the eye and the face that fills the view, null for everyone else */
    private static void stop(Run run, Player player, double[] at, int clock, Vec3 view) {
        run.judged.add(player.getId());
        // It throws them to one side and goes past on the other. Heard of late, it is already past them and only the burst is left to show.
        if (run.at < at[1]) { run.held = clock; run.victim = player.getId(); run.grip = run.aside - at[0]; run.struck = at[1]; run.side = -side(at[0], run.cue.seed); }
        run.cue.hits.add(new Hit(view != null ? view : run.cue.effect.point(at[0], at[1] - .45).add(0, player.getY() - run.cue.effect.origin().y + player.getBbHeight() * .68, 0), clock, side(at[0], run.cue.seed), view != null));
    }
    /**
     * The same run towards someone in the lane: a little slower from the start, so that the shoulder, and not the middle of the body,
     * is at them in the tick the hit is decided, still coming on.
     */
    static double towards(double way, double along) { return way * Math.max(0, 1 - GAP / along); }
    /** Blocks covered after this many ticks. */
    static double way(double extent, double age, int length) { return extent * SentinelCharge.covered(age / length); }
    /** Off to the side they already stand on; whoever stands in the very middle goes the same way on every client. */
    static int side(double side, int seed) { return Math.abs(side) < .12 ? (seed & 1) == 0 ? 1 : -1 : side < 0 ? -1 : 1; }
    private ChargeRun() {}
}
