package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;
import cn.saodg.platform.forge.network.CombatEffect.Style;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecoilTest {
    private static final AttackZone SWEEP = new AttackZone(AttackZone.Shape.CONE, 3.5, .87), LANE = new AttackZone(AttackZone.Shape.LANE, 9, 1.5);
    /** Every attack comes from the north and strikes towards positive z. */
    private static CombatEffect blow(Style style, AttackZone zone) { return new CombatEffect(CombatEffect.Kind.IMPACT, style, 1, 2, Vec3.ZERO, 0, 1, zone, 0, 0); }

    @Test void lowSweepTugsSidewaysAndHighCleavePressesDown() {
        var low = Recoil.of(blow(Style.HEAVY, SWEEP), 0, 2, 180, 1, 0);
        var high = Recoil.of(blow(Style.BOSS, SWEEP), 0, 2, 180, 1, 0);
        assertTrue(low.yaw() > low.pitch() && high.pitch() > high.yaw());
        assertTrue(high.pitch() > low.pitch() * 2);
        assertEquals(0, Recoil.of(blow(Style.BOSS, SWEEP), 0, 2, 180, 0, 0).size());
        assertTrue(SweepBlade.edgeHeight(true, 1.42, 1.77, .12) > 2.5);
        assertTrue(SweepBlade.edgeHeight(true, 1.42, 1.77, .93) < .25);
    }
    @Test void theHeadSnapsOnceAndComesToRest() {
        assertEquals(0, Recoil.swing(0)); assertEquals(1, Recoil.swing(1.5F), 1.0E-4); assertEquals(0, Recoil.swing(Recoil.TICKS)); assertEquals(0, Recoil.swing(500));
        float low = 0; for (float age = 1.5F; age < Recoil.TICKS; age += .1F) { low = Math.min(low, Recoil.swing(age)); assertTrue(Math.abs(Recoil.swing(age + .1F) - Recoil.swing(age)) < .12F); } assertTrue(low < -.05F && low > -.5F);
    }
    @Test void itFollowsTheBlow() {
        var front = Recoil.of(blow(Style.BOSS, LANE), 0, 4, 180, 1, 0); assertTrue(front.pitch() > 3, "Facing the charge, the view drops, as the damage tilt of the game does"); assertEquals(0, front.yaw(), .01);
        var back = Recoil.of(blow(Style.BOSS, LANE), 0, 4, 0, 1, 0); assertTrue(back.pitch() < -3, "Struck in the back, it goes up");
        // Facing the attacker, its swing from the right of its own view to the left travels to the player's right.
        var swept = Recoil.of(blow(Style.HEAVY, SWEEP), 0, 2, 180, 1, 0); assertTrue(swept.yaw() > .5F); assertTrue(swept.roll() < 0);
        var left = Recoil.of(blow(Style.BOSS, AttackZone.circle(5)), 3, 0, 180, 1, 0); var right = Recoil.of(blow(Style.BOSS, AttackZone.circle(5)), -3, 0, 180, 1, 0); assertEquals(-left.yaw(), right.yaw(), .01); assertTrue(left.yaw() != 0);
    }
    @Test void aGuardThatHeldPushesLessAndTheOtherWay() {
        var hit = Recoil.of(blow(Style.HEAVY, SWEEP), 0, 2, 180, 1, 0); var held = Recoil.guarded(blow(Style.HEAVY, SWEEP), -1, 1, 0); assertTrue(hit.pitch() > 0 && held.pitch() < 0); assertTrue(held.size() < hit.size());
        assertTrue(Recoil.guarded(blow(Style.BOSS, SWEEP), 1, 1, 0).size() > held.size()); assertEquals(0, Recoil.guarded(blow(Style.BOSS, SWEEP), 1, 0, 0).size());
    }
    @Test void heavierBlowsThrowFurtherAndTheSwitchStopsThem() {
        assertTrue(Recoil.weight(blow(Style.BOSS, LANE)) > Recoil.weight(blow(Style.BOSS, AttackZone.circle(5)))); assertTrue(Recoil.weight(blow(Style.BOSS, SWEEP)) > Recoil.weight(blow(Style.HEAVY, SWEEP)));
        assertEquals(0, Recoil.of(blow(Style.BOSS, LANE), 0, 4, 180, 0, 0).size());
    }
    @Test void aChargeThrowsTheViewAsideAndANearMissOnlyTugsAtIt() {
        var right = Recoil.rammed(blow(Style.BOSS, LANE), 1, 180, 1, 5); var left = Recoil.rammed(blow(Style.BOSS, LANE), -1, 180, 1, 5); assertEquals(-left.yaw(), right.yaw(), .01); assertEquals(-left.roll(), right.roll(), .01);
        assertTrue(Math.abs(right.roll()) > 3 * Math.abs(right.pitch()), "Sideways, not down the lane"); assertTrue(right.yaw() > 0 != right.roll() < 0, "The head is wrenched round to the side the body goes past on"); assertTrue(right.size() > Recoil.of(blow(Style.BOSS, LANE), 0, 4, 180, 1, 0).size());
        var tug = Recoil.brushed(blow(Style.BOSS, LANE), 2.4, 180, 1, 5); assertTrue(tug.size() > 0 && tug.size() < right.size() * .6F); assertTrue(tug.roll() * right.roll() < 0, "Towards the lane, not away from it");
        assertEquals(0, Recoil.rammed(blow(Style.BOSS, LANE), 1, 180, 0, 5).size());
    }
}
