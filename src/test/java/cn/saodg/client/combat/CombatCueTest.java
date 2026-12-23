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
}
