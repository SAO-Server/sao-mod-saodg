package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatCueTest {
    private static CombatEffect effect(int elapsed) {
        return new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.BOSS, 3, 9, Vec3.ZERO, 0, 1, AttackZone.circle(4), 20, elapsed);
    }
    @Test void windupFillsExactlyWhenTheHitLands() {
        var cue = new CombatCue(effect(0), null, 100);
        assertEquals(0, cue.progress(100, 0)); assertEquals(.5F, cue.progress(110, 0), 1.0E-6); assertEquals(1, cue.progress(120, 0), 1.0E-6);
        assertEquals(1, cue.progress(125, 0), "An overdue windup stays full instead of overflowing");
    }
    @Test void latePlayersJoinMidSweepAndJitterDoesNotJumpIt() {
        var late = new CombatCue(effect(15), null, 200); assertEquals(.75F, late.progress(200, 0), 1.0E-6); assertEquals(1, late.opacity(200, 0));
        late.apply(effect(18), 204); assertEquals(.95F, late.progress(204, 0), 1.0E-6, "One tick of jitter is ignored");
        late.apply(effect(10), 204); assertEquals(.5F, late.progress(204, 0), 1.0E-6, "A real drift is corrected");
    }
    @Test void everyWindupEndsEvenWithoutAnOutcome() {
        var cue = new CombatCue(effect(0), null, 0); int clock = 0;
        while (!cue.finished(clock) && clock < 200) { cue.expire(++clock); }
        assertTrue(clock > 20 && clock < 45, "Lost outcome must clear soon after the hit, ended at " + clock);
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
        assertEquals(1, cue.opacity(32, 0), 1.0E-6); assertFalse(cue.finished(32)); assertTrue(cue.finished(45));
    }
    @Test void theFloorStaysBrokenAfterASlamButTheWarningDoesNot() {
        var slam = new CombatCue(effect(0), null, 0); assertEquals(0, slam.scar(5, 0), "Nothing is broken before the blow");
        slam.apply(effect(0).as(CombatEffect.Kind.IMPACT, 0), 20);
        assertEquals(1, slam.scar(20, 0)); assertEquals(1, slam.progress(38, 0), 1.0E-6, "The burst itself is over"); assertTrue(slam.scar(38, 0) > .9F); assertFalse(slam.finished(38));
        assertTrue(slam.scar(50, 0) < slam.scar(42, 0)); assertTrue(slam.finished(64)); assertEquals(0, slam.scar(64, 0));
        var charge = new CombatCue(effect(0), null, 0); charge.apply(effect(0).as(CombatEffect.Kind.IMPACT, 12), 20); assertEquals(0, charge.scar(21, 0));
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
        var unseen = new CombatCue(charge.effect, null, 20); assertEquals(.5F, unseen.travelled(Double.NaN, 26, 0), 1.0E-6, "Without a body the clock has to do");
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
