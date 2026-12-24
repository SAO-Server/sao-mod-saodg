package cn.saodg.application;

import cn.saodg.application.GuardedBlow.Outcome;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuardedBlowTest {
    @Test void onlyAGuardThatHeldIsAnswered() {
        assertEquals(Outcome.BLOCKED, GuardedBlow.outcome(true, false)); assertEquals(Outcome.HURT, GuardedBlow.outcome(false, true));
        assertEquals(Outcome.HURT, GuardedBlow.outcome(true, true), "Part of the blow came through"); assertEquals(Outcome.NOTHING, GuardedBlow.outcome(false, false), "Refused without a guard, for example right after another hit");
    }
    @Test void theCueStandsAtTheShieldAndPointsAtTheAttacker() {
        var stands = new Vec3(10, 64, -3); var cue = GuardedBlow.cue(CombatEffect.Style.HEAVY, 5, 42, stands.add(3, 1.5, 4), stands);
        assertEquals(CombatEffect.Kind.BLOCK, cue.kind()); assertEquals(42, cue.entity()); assertEquals(.6F, cue.facingX(), 1.0E-5); assertEquals(.8F, cue.facingZ(), 1.0E-5);
        assertEquals(64 + CombatEffect.GUARD_HEIGHT, cue.origin().y, 1.0E-6); var held = cue.origin().subtract(stands); assertTrue(held.x > .2 && held.z > .3 && Math.hypot(held.x, held.z) < 1);
        assertDoesNotThrow(() -> GuardedBlow.cue(CombatEffect.Style.BOSS, 6, 42, stands, stands), "A boss may stand in its victim");
    }
}
