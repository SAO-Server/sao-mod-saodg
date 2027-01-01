package cn.saodg.client;

import cn.saodg.client.combat.CombatEffectsClient;
import cn.saodg.client.combat.CounterReach;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/** Follows the combat state the server already syncs and times the moves between two states. Presentation only. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
final class AttackPoses {
    private static final int BLEND_TICKS = 3;
    private static final class Track {
        AttackPose.Kind kind = AttackPose.Kind.SWEEP; AttackPose.Move move = AttackPose.Move.REST; int since; AttackPose from = AttackPose.NONE; float tension, nextTension; boolean seen;
        Counter counter;
        float guard, nextGuard;
        float lead, nextLead;
        boolean cut() { return kind == AttackPose.Kind.CLEAVE || kind == AttackPose.Kind.SWEEP; }
    }
    private record Counter(int start, float delay, float side, AttackPose.Kind kind) {
        AttackPose apply(AttackPose pose, float partial) {
            float age = clock - start + partial - delay;
            return kind == AttackPose.Kind.CLEAVE ? pose.drivenBack(age, side) : pose.counter(age, side);
        }

        boolean finished(DungeonEnemy enemy) {
            float age = clock - start - delay;
            if (kind == AttackPose.Kind.CLEAVE) {
                return age >= AttackPose.DRIVE_TICKS || !cleaveRecovery(enemy.sentinelAttack(), enemy.combatState(),
                        enemy.sentinelPhase(), CombatEffectsClient.ending(enemy.getId()), true);
            }
            return age >= AttackPose.COUNTER_TICKS || enemy.sentinelAttack() >= 0 || enemy.combatRole() != 0;
        }
    }

    // After the opening closes the Sentinel may finish finding its feet in idle.
    static boolean cleaveRecovery(int attack, int state, int phase, CombatEffectsClient.Ending ending, boolean continuing) {
        return (attack == 4 || continuing && attack == -1) && state == 0 && phase != 1 && phase != 4
                && ending == CombatEffectsClient.Ending.LANDED;
    }

    private static boolean opening(DungeonEnemy enemy, Track track) {
        if (track == null || track.counter != null || !track.cut()
                || track.move != AttackPose.Move.STRIKE && track.move != AttackPose.Move.RECOVER) {
            return false;
        }
        // Preserve the blade and its afterglow. A second hit keeps the shorter hip reaction.
        if (track.move == AttackPose.Move.STRIKE && clock - track.since < AttackPose.swing(track.kind) + 7) { return false; }
        if (track.kind == AttackPose.Kind.CLEAVE) {
            if (!cleaveRecovery(enemy.sentinelAttack(), enemy.combatState(), enemy.sentinelPhase(),
                    CombatEffectsClient.ending(enemy.getId()), false)) { return false; }
        } else if (enemy.combatRole() != 0 || enemy.combatState() != 2 || enemy.sentinelAttack() >= 0) {
            return false;
        }
        return true;
    }

    // The local sword can start moving while the server is still deciding the hit.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void prepare(AttackEntityEvent event) {
        if (event.getEntity() instanceof LocalPlayer me && event.getTarget() instanceof DungeonEnemy enemy
                && me.level() == level && opening(enemy, TRACKS.get(enemy.getId()))) {
            CounterReach.prepare(me, enemy);
        }
    }

    /** Only a confirmed local sword hit in an opening may take over the pose. */
    static boolean counter(DungeonEnemy enemy, float delay, float side) {
        var track = TRACKS.get(enemy.getId());
        if (!opening(enemy, track)) { return false; }
        track.counter = new Counter(clock, delay, side, track.kind);
        return true;
    }

    private static final Map<Integer, Track> TRACKS = new HashMap<>();
    private static ClientLevel level;
    private static int clock;

    @SubscribeEvent static void tick(TickEvent.ClientTickEvent event) {
        var client = Minecraft.getInstance(); if (event.phase != TickEvent.Phase.END || client.isPaused()) { return; }
        if (level != client.level) { level = client.level; TRACKS.clear(); }
        if (level == null) { return; }
        clock++; TRACKS.values().forEach(track -> track.seen = false);
        for (var entity : level.entitiesForRendering()) { if (entity instanceof DungeonEnemy enemy && enemy.isAlive()) { follow(enemy); } }
        TRACKS.values().removeIf(track -> !track.seen);
    }
    private static void follow(DungeonEnemy enemy) {
        int attack = enemy.sentinelAttack(), state = enemy.combatState(), role = enemy.combatRole(); boolean winding = attack >= 0 && attack <= 2 || state == 1;
        boolean idleVanguard = role == 0 && state == 0 && attack < 0;
        var track = TRACKS.get(enemy.getId());
        float warning = idleVanguard ? CombatEffectsClient.cleaveGuard(enemy) : 0;
        boolean planted = idleVanguard && (warning != 0 || track != null && track.nextGuard != 0) && planted(enemy);
        if (track == null) {
            if (attack < 0 && state == 0 && warning == 0) { return; }
            TRACKS.put(enemy.getId(), track = new Track());
        }
        track.seen = true; var before = track.move; var next = before;
        // The end of an attack is one state change; whether it landed, broke or was called off comes with its cue.
        var ending = CombatEffectsClient.ending(enemy.getId());
        // The swing leaves just before the hit, so the arm and the blow arrive together.
        // A charge is not a swing: it digs in until the body really goes.
        if (winding) {
            float release = attack == 0 ? AttackPose.swing(AttackPose.Kind.CLEAVE)
                    : attack < 0 && role >= 0 ? AttackPose.swing(AttackPose.Kind.values()[role]) : AttackPose.STRIKE_TICKS;
            next = attack != 2 && CombatEffectsClient.landing(enemy.getId(), release) ? AttackPose.Move.STRIKE : AttackPose.Move.WINDUP;
        }
        else if (attack == 3) { next = CombatEffectsClient.running(enemy.getId(), 0) > 0 ? AttackPose.Move.WINDUP : AttackPose.Move.STRIKE; }
        else if (state == 3) { next = before == AttackPose.Move.WINDUP || before == AttackPose.Move.STRIKE ? ending == CombatEffectsClient.Ending.CALLED_OFF ? AttackPose.Move.RECOVER : AttackPose.Move.REEL : before == AttackPose.Move.REST ? AttackPose.Move.RECOVER : before; }
        else if (attack == 4 || state == 2) { next = before == AttackPose.Move.WINDUP ? ending == CombatEffectsClient.Ending.CALLED_OFF ? AttackPose.Move.RECOVER : AttackPose.Move.STRIKE : before == AttackPose.Move.REST ? AttackPose.Move.RECOVER : before; }
        else if (before == AttackPose.Move.WINDUP && ending == CombatEffectsClient.Ending.LANDED) { next = AttackPose.Move.STRIKE; }
        else if (before != AttackPose.Move.STRIKE || clock - track.since > AttackPose.lasting(track.kind)) { next = AttackPose.Move.REST; }
        // Only a body that is not already drawing back again or still charging is thrown off its swing.
        if (!winding && attack != 3 && before != AttackPose.Move.RECOIL && CombatEffectsClient.thrownBack(enemy.getId())) { next = AttackPose.Move.RECOIL; }
        else if (before == AttackPose.Move.RECOIL && !winding && state == 0 && attack < 0 && clock - track.since <= AttackPose.RECOIL_TICKS) { next = before; }
        if (next == before && (next == AttackPose.Move.STRIKE && clock - track.since > AttackPose.lasting(track.kind) + AttackPose.SETTLE_TICKS
                || next == AttackPose.Move.RECOIL && clock - track.since > AttackPose.RECOIL_TICKS
                || next == AttackPose.Move.REEL && clock - track.since > AttackPose.REEL_TICKS)) { next = AttackPose.Move.RECOVER; }
        var kind = attack >= 0 && attack <= 3 ? new AttackPose.Kind[] {AttackPose.Kind.CLEAVE, AttackPose.Kind.SLAM, AttackPose.Kind.CHARGE, AttackPose.Kind.CHARGE}[attack]
                : winding && role >= 0 ? AttackPose.Kind.values()[role] : track.kind;
        if (next != before || winding && kind != track.kind) { track.from = pose(track, 0); track.since = clock; track.move = next; track.kind = kind; }
        // An idle Vanguard braces for the Sentinel's arc. It never receives a hit or starts an attack here.
        if (next == AttackPose.Move.REST && idleVanguard) {
            track.guard = track.nextGuard;
            track.nextGuard = AttackPose.guardStep(track.guard, planted ? warning : 0, planted);
        } else {
            track.guard = track.nextGuard = 0;
        }
        // Return to rest through the step. Fresh attack cues and true breaks take priority.
        if (track.counter != null && (winding || state == 3 || next == AttackPose.Move.RECOIL || track.counter.finished(enemy))) {
            if (winding && next != before) { track.from = track.counter.apply(track.from, 0); }
            track.counter = null;
        }
        // A charge holds its lunge for as long as the body is still seen moving.
        if ((attack == 3 || track.move == AttackPose.Move.STRIKE && track.kind == AttackPose.Kind.CHARGE && CombatEffectsClient.charging(enemy.getId())) && clock - track.since > AttackPose.STRIKE_TICKS + 2) { track.since = clock - (int) AttackPose.STRIKE_TICKS - 2; }
        float shown = CombatEffectsClient.windup(enemy.getId()); track.tension = shown >= 0 ? shown : attack == 3 ? 1 : Math.min(1, (clock - track.since) / 30F);
        track.nextTension = shown >= 0 && track.cut() && track.move == AttackPose.Move.WINDUP
                ? CombatEffectsClient.windup(enemy.getId(), 1) : track.tension;
        if (track.cut() && next == AttackPose.Move.WINDUP && shown >= 0) {
            track.lead = AttackPose.lead(kind, track.tension);
            track.nextLead = AttackPose.lead(kind, track.nextTension);
        } else if (track.cut() && next == AttackPose.Move.STRIKE) {
            // Keep the wrist on the same curve across the tick that changes the tracked move.
            track.lead = track.nextLead;
        } else {
            track.lead = track.nextLead = 0;
        }
    }
    private static boolean planted(DungeonEnemy enemy) {
        if (enemy.isPassenger() || enemy.isSwimming() || enemy.walkAnimation.speed() >= .15F || enemy.hurtTime > 0) {
            return false;
        }
        // A stationary remote mob can stop sending movement before its ground flag settles. Check under its soles.
        return enemy.onGround() || !enemy.level().noCollision(enemy, enemy.getBoundingBox().deflate(.04, 0, .04).move(0, -.05, 0));
    }
    /** A confirmed local counter can steady the legs without changing the entity's walk clock. */
    static float counterSupport(DungeonEnemy enemy, float partial) {
        var track = TRACKS.get(enemy.getId());
        if (track == null || track.counter == null || !enemy.isAlive() || enemy.isPassenger() || enemy.isSwimming()) {
            return 0;
        }
        var hit = track.counter;
        float age = clock - hit.start + partial - hit.delay;
        int duration = hit.kind == AttackPose.Kind.CLEAVE ? AttackPose.DRIVE_TICKS : AttackPose.COUNTER_TICKS;
        float strength = CounterFooting.support(age, duration, enemy.getX() - enemy.xo,
                enemy.getY() - enemy.yo, enemy.getZ() - enemy.zo);
        if (strength == 0) { return 0; }
        boolean grounded = enemy.onGround()
                || !enemy.level().noCollision(enemy, enemy.getBoundingBox().deflate(.04, 0, .04).move(0, -.05, 0));
        return grounded ? strength : 0;
    }

    static AttackPose of(DungeonEnemy enemy, float partial) {
        var track = TRACKS.get(enemy.getId());
        if (track == null) { return AttackPose.NONE; }
        var body = pose(track, partial);
        return track.counter == null ? body : track.counter.apply(body, partial);
    }
    /** See {@link AttackPose#press}. */
    static float press(DungeonEnemy enemy, float partial) {
        var track = TRACKS.get(enemy.getId()); if (track == null) { return 0; }
        // The cut already lowers the hips and braces each leg. Whole-body squash would move both feet.
        if (track.cut()) { return 0; }
        return AttackPose.press(track.move, track.move == AttackPose.Move.STRIKE ? Math.max(0, clock - track.since + partial - AttackPose.swing(track.kind) + AttackPose.STRIKE_TICKS) : clock - track.since + partial, track.tension) + (track.kind == AttackPose.Kind.CHARGE && track.move == AttackPose.Move.WINDUP ? AttackPose.dip(CombatEffectsClient.running(enemy.getId(), partial), CombatEffectsClient.STROKES, CombatEffectsClient.STROKE) : 0);
    }
    /** See {@link AttackPose#scrape}. */
    static float scrape(DungeonEnemy enemy, float partial) {
        var track = TRACKS.get(enemy.getId()); return track == null || track.kind != AttackPose.Kind.CHARGE || track.move != AttackPose.Move.WINDUP ? 0 : AttackPose.scrape(CombatEffectsClient.running(enemy.getId(), partial), CombatEffectsClient.STROKES, CombatEffectsClient.STROKE);
    }
    private static AttackPose pose(Track track, float partial) {
        float age = clock - track.since + partial;
        float tension = track.tension + partial * (track.nextTension - track.tension);
        var pose = track.move == AttackPose.Move.REST && (track.guard != 0 || track.nextGuard != 0)
                ? AttackPose.guard(track.guard + partial * (track.nextGuard - track.guard))
                : AttackPose.onCue(track.kind, track.move, age, tension, clock % 24000 + partial,
                        track.lead + partial * (track.nextLead - track.lead));
        // A blow has to snap; everything else eases out of whatever the body was doing.
        return track.move == AttackPose.Move.STRIKE ? pose : track.from.to(pose, AttackPose.smooth(age / BLEND_TICKS));
    }
    private AttackPoses() {}
}
