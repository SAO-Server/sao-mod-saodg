package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.CombatEffects;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CombatCueTest {
    private static CombatEffect effect(int elapsed) {
        return new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.BOSS, 3, 9, Vec3.ZERO, 0, 1, AttackZone.circle(4), 20, elapsed);
    }
    @Test void onlyAnotherActorsLiveCleaveWarnsABystanderOnThisFloorInsideItsArc() {
        var fan = new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35));
        var cleave = new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.BOSS, 3, 9, Vec3.ZERO, 0, 1, fan, 30, 0);
        var guard = new CombatCue(cleave, null, 100);
        var right = new Vec3(1, 0, 2);
        float early = CombatEffectsClient.cleaveGuard(guard, 7, right, 0, 101);
        assertTrue(early > 0);
        assertTrue(CombatEffectsClient.cleaveGuard(guard, 7, right, 0, 108) > early);
        assertEquals(-early, CombatEffectsClient.cleaveGuard(guard, 7, right, 180, 101));
        assertEquals(0, CombatEffectsClient.cleaveGuard(guard, 9, right, 0, 101));
        assertEquals(0, CombatEffectsClient.cleaveGuard(guard, 7, new Vec3(1, 0, -2), 0, 101));
        assertEquals(0, CombatEffectsClient.cleaveGuard(guard, 7, right.add(0, 3, 0), 0, 101));
        assertEquals(0, CombatEffectsClient.cleaveGuard(new CombatCue(effect(0), null, 100), 7, right, 0, 101));
        guard.stop(109);
        assertEquals(0, CombatEffectsClient.cleaveGuard(guard, 7, right, 0, 109));
    }

    @Test void windupFillsExactlyWhenTheHitLands() {
        var cue = new CombatCue(effect(0), null, 100);
        for (int elapsed = 0; elapsed <= 20; elapsed++) {
            if (elapsed % CombatEffects.RESYNC_INTERVAL == 0 && elapsed < 20) { cue.apply(effect(elapsed), 100 + elapsed); } assertEquals(elapsed / 20F, cue.progress(100 + elapsed, 0), 1.0E-6);
        }
        assertEquals(1, cue.progress(125, 0), "An overdue windup stays full instead of overflowing");
    }
    @Test void latePlayersJoinMidSweepAndADriftIsMadeUpWithoutAJump() {
        var late = new CombatCue(effect(10), null, 200); assertEquals(.5F, late.progress(200, 0), 1.0E-6); assertEquals(1, late.opacity(200, 0));
        late.apply(effect(15), 207); assertEquals(.85F, late.progress(207, 0), 1.0E-6, "The sweep never turns back");
        assertEquals(1, late.progress(214, 0), 1.0E-6, "Five server ticks are left, which took seven here"); assertTrue(late.progress(212, 0) < .97F);
        var held = new CombatCue(effect(0), null, 50); held.apply(effect(5), 50); held.apply(effect(10), 50); assertEquals(.5F, held.progress(50, 0), 1.0E-6, "Messages that arrive together start from the last one");
        late.apply(effect(10), 208); assertTrue(late.progress(208, 0) > .85F, "An older message says nothing new");
    }
    /** What the server sends for one attack, at a given number of client ticks per server tick. */
    private static List<Float> windup(int duration, int slow) {
        var cue = new CombatCue(new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 4, 9, Vec3.ZERO, 0, 1, AttackZone.circle(3), duration, 0), null, 0); var shown = new ArrayList<Float>(); float before = 0;
        for (int clock = 0; clock < duration * slow; clock++) {
            if (clock > 0 && clock % slow == 0 && clock / slow % CombatEffects.RESYNC_INTERVAL == 0) { cue.apply(cue.effect.at(clock / slow), clock); }
            cue.expire(clock); assertEquals(CombatCue.Mode.WINDUP, cue.mode, duration + " ticks at 1/" + slow + " gone at " + clock);
            if (clock >= 3) { assertEquals(1, cue.opacity(clock, 0), duration + " ticks at 1/" + slow + " dim at " + clock); }
            assertTrue(cue.progress(clock, 0) >= before, "The sweep never turns back"); before = cue.progress(clock, 0); shown.add(before);
        }
        cue.apply(cue.effect.as(CombatEffect.Kind.IMPACT, 0), duration * slow); assertEquals(CombatCue.Mode.IMPACT, cue.mode); return shown;
    }
    @Test void aZoneStaysUntilTheBlowHoweverSlowTheServerIs() {
        for (int duration : new int[] {18, 24, 40, 60}) { for (int slow = 1; slow <= 5; slow++) {
            var shown = windup(duration, slow); int end = duration * slow; String where = duration + " ticks at 1/" + slow;
            assertTrue(shown.get(end - 1) > .93F, where + " must be all but full right before the blow, was " + shown.get(end - 1));
            if (slow <= 2) { assertTrue(shown.get(end - 1 - end / 5) < .9F, where + " must not be full long before the blow"); }
        } }
    }
    /** The server starts the swing its own seven ticks early; it has to peak with the blow at any speed. */
    @Test void theSwingStartsAsLongBeforeTheBlowOnASlowServer() {
        int lead = CombatEffects.SWING_LEAD;
        for (int duration : new int[] {18, 24, 40}) { for (int slow = 1; slow <= 4; slow++) {
            var cue = new CombatCue(new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 4, 9, Vec3.ZERO, 0, 1, AttackZone.circle(3), duration, 0), null, 0); int blow = duration * slow, sent = (duration - lead) * slow, start = -1;
            for (int clock = 0; clock < blow; clock++) {
                if (clock > 0 && clock % slow == 0 && clock / slow % CombatEffects.RESYNC_INTERVAL == 0) { cue.apply(cue.effect.at(clock / slow), clock); }
                if (start < 0 && clock >= sent && cue.due(clock, lead)) { start = clock; }
            }
            String where = duration + " ticks at 1/" + slow; assertTrue(start >= 0, where + " must be heard");
            if (slow == 1) { assertEquals(lead, blow - start, where + " is not held back"); }
            assertTrue(Math.abs(blow - start - lead) <= 2, where + " starts " + (blow - start) + " ticks before the blow");
        } }
        var stopped = new CombatCue(effect(0), null, 0); stopped.stop(15); assertFalse(stopped.due(19, lead), "A windup that was called off swings at nobody");
    }
    @Test void aWindupNobodyMentionsAgainLetsGo() {
        var cue = new CombatCue(effect(0), null, 0); int clock = 0;
        while (!cue.finished(clock) && clock < 200) { cue.expire(++clock); }
        assertTrue(clock >= WindupClock.PATIENCE_TICKS && clock < 55, "Nothing may stay forever, ended at " + clock);
        cue.apply(effect(5), clock); assertEquals(CombatCue.Mode.WINDUP, cue.mode, "The server was only stuck, and the blow is still to come");
        cue.stop(clock + 1); cue.apply(effect(10), clock + 5); assertEquals(CombatCue.Mode.FADE, cue.mode, "Called off here, so a repeat does not bring it back");
    }
    @Test void stoppedWindupDimsWhereItWasInsteadOfFinishing() {
        var cue = new CombatCue(effect(0), null, 0); cue.apply(effect(0).as(CombatEffect.Kind.FADE, 0), 8);
        assertEquals(CombatCue.Mode.FADE, cue.mode); assertEquals(.4F, cue.progress(11, 0), 1.0E-6);
        assertTrue(cue.opacity(11, 0) < cue.opacity(8, 0)); assertTrue(cue.finished(20));
        var broken = new CombatCue(effect(0), null, 0); broken.apply(effect(0).as(CombatEffect.Kind.BREAK, 0), 8);
        broken.stop(9); assertEquals(CombatCue.Mode.BREAK, broken.mode, "Losing the entity must not cut the break short");
    }
    @Test void dashFrontTravelsWithTheBossThenTrailsOff() {
        var cue = new CombatCue(effect(0), null, 0); cue.apply(effect(0).as(CombatEffect.Kind.IMPACT, 12), 20);
        assertEquals(CombatCue.Mode.DASH, cue.mode); assertEquals(.5F, cue.progress(26, 0), 1.0E-6);
        assertEquals(1, cue.opacity(32, 0), 1.0E-6); assertEquals(0, cue.opacity(35, 0), 1.0E-6); assertFalse(cue.finished(45), "The broken floor outlives the light"); assertTrue(cue.finished(80));
    }
    @Test void theFloorStaysBrokenAfterASlamButTheWarningDoesNot() {
        var slam = new CombatCue(effect(0), null, 0); assertEquals(0, slam.scar(5, 0), "Nothing is broken before the blow");
        slam.apply(effect(0).as(CombatEffect.Kind.IMPACT, 0), 20);
        assertEquals(1, slam.scar(20, 0)); assertEquals(1, slam.progress(38, 0), 1.0E-6, "The burst itself is over"); assertTrue(slam.scar(38, 0) > .9F); assertFalse(slam.finished(38));
        assertTrue(slam.scar(50, 0) < slam.scar(42, 0)); assertTrue(slam.finished(64)); assertEquals(0, slam.scar(64, 0));
        var charge = new CombatCue(effect(0), null, 0); charge.apply(effect(0).as(CombatEffect.Kind.IMPACT, 12), 20); assertEquals(1, charge.scar(32, 0), "It breaks the floor it ran over as well"); assertEquals(12, charge.run()); assertEquals(0, slam.run());
    }
    @Test void theColourOfAWarningEndsWithTheBlow() {
        assertEquals(1, CombatCue.alight(0)); assertEquals(1, CombatCue.alight(1.5)); assertEquals(0, CombatCue.alight(2.5)); assertEquals(0, CombatCue.alight(20));
    }

    @Test void anOrdinaryBlowLeavesItsMarkSixTicksLongerThanItsLight() {
        for (var zone : new AttackZone[] {new AttackZone(AttackZone.Shape.CONE, 3.5, .87), new AttackZone(AttackZone.Shape.LANE, 5, .8), AttackZone.circle(2.75)}) {
            var hit = new CombatCue(new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 5, 9, Vec3.ZERO, 0, 1, zone, 20, 0), null, 0); hit.apply(hit.effect.as(CombatEffect.Kind.IMPACT, 0), 20);
            int over = 20; while (hit.progress(over, 0) < 1) { over++; } assertTrue(hit.scar(over + 6, 0) > 0, zone + ""); assertFalse(hit.finished(over + 6)); assertTrue(hit.finished(over + 16));
        }
    }
    @Test void theFireOfAChargeStaysOnTheBodyAndNeverTurnsBack() {
        var lane = new AttackZone(AttackZone.Shape.LANE, 10, 1.5); var charge = new CombatCue(new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.BOSS, 6, 9, Vec3.ZERO, 0, 1, lane, 20, 0), null, 0); charge.apply(charge.effect.as(CombatEffect.Kind.IMPACT, 12), 20);
        assertEquals(.25F, charge.travelled(2.5, 26, 0), 1.0E-6, "The clock says half, the body is drawn at a quarter"); assertEquals(.25F, charge.travelled(2.1, 26, 0), 1.0E-6); assertEquals(1, charge.travelled(11, 33, 0), 1.0E-6);
        var unseen = new CombatCue(charge.effect, null, 20); assertEquals((float) cn.saodg.domain.encounter.SentinelCharge.covered(.5), unseen.travelled(Double.NaN, 26, 0), 1.0E-6, "Without a body the clock has to do, at the pace the server runs it");
    }
    @Test void onlyAttacksMayLookLikeOneOnTheFloor() {
        for (var style : CombatEffect.Style.values()) { for (var kind : new CombatEffect.Kind[] {CombatEffect.Kind.SPAWN, CombatEffect.Kind.PHASE, CombatEffect.Kind.DEFEAT}) {
            var cue = new CombatCue(new CombatEffect(kind, style, 7, 9, Vec3.ZERO, 0, 1, AttackZone.circle(4), 30, 0), null, 0); var tint = CombatPalette.floor(cue).tint();
            assertTrue(tint.z > .8F && tint.z >= tint.y, kind + " " + style + " must stay white or violet");
        } }
    }
    @Test void dustMayOutliveTheBlowThatRaisedIt() {
        var slam = new CombatCue(effect(0), null, 0); slam.apply(effect(0).as(CombatEffect.Kind.IMPACT, 0), 20);
        slam.dust.add(new BlastDust(Vec3.ZERO, new Vec3(.5, .02, 0), 0, 1, .9F, 20, 60, 3, new org.joml.Vector3f(1, 1, 1), 0));
        assertFalse(slam.finished(70)); assertTrue(slam.finished(81)); assertTrue(slam.dust.isEmpty());
    }
    @Test void aGuardThatHeldFlashesBrieflyAndCannotBeCalledOff() {
        var at = new CombatEffect(CombatEffect.Kind.BLOCK, CombatEffect.Style.HEAVY, 8, 9, Vec3.ZERO, 0, 1, AttackZone.circle(.9), 0, 0); var guard = new CombatCue(at, null, 10); guard.stop(11);
        assertEquals(CombatCue.Mode.BLOCK, guard.mode); assertEquals(CombatPalette.GUARD, CombatPalette.of(guard)); assertEquals(0, guard.scar(12, 0)); assertFalse(guard.finished(20)); assertTrue(guard.finished(30));
    }
    @Test void aDefeatedBossIsNotOneMoreAttack() {
        var zone = AttackZone.circle(14); var defeat = new CombatCue(new CombatEffect(CombatEffect.Kind.DEFEAT, CombatEffect.Style.BOSS, 4, 9, Vec3.ZERO, 0, 1, zone, 40, 0), null, 0);
        assertTrue(defeat.victory()); assertFalse(new CombatCue(effect(0), null, 0).victory());
        assertEquals(CombatPalette.VICTORY, CombatPalette.of(defeat)); assertNotEquals(CombatPalette.of(new CombatCue(effect(0), null, 0)), CombatPalette.of(defeat));
    }
}
