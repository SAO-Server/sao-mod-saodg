package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class EnemyBehaviorTest {
    private EnemyBehavior behavior(EnemyBehavior.Role role, boolean interruptible) {
        return new EnemyBehavior(role, 20, 30, 8, 3, .5, 50, 1, .2, interruptible);
    }
    @Test
    void telegraphGeometryHasFixedDirectionalAndRadiusBoundaries() {
        var cone = behavior(EnemyBehavior.Role.VANGUARD, false);
        assertTrue(cone.contains(0, 3, 0, 1)); assertTrue(cone.contains(0, 0, 0, 1));
        assertTrue(cone.contains(3 * Math.sin(Math.toRadians(50)), 3 * Math.cos(Math.toRadians(50)), 0, 1));
        assertFalse(cone.contains(0, -1, 0, 1)); assertFalse(cone.contains(3, 0, 0, 1)); assertFalse(cone.contains(0, 3.01, 0, 1));
        var line = behavior(EnemyBehavior.Role.DUELIST, false);
        assertTrue(line.contains(.5, 3, 0, 1)); assertFalse(line.contains(.51, 3, 0, 1)); assertFalse(line.contains(0, -.01, 0, 1));
        var circle = behavior(EnemyBehavior.Role.CHANNELER, true);
        assertTrue(circle.contains(-3, 0, 0, 1)); assertFalse(circle.contains(3, .1, 0, 1));
        assertFalse(circle.contains(0, 0, 0, 0)); assertFalse(cone.contains(Double.NaN, 1, 0, 1));
    }
    @Test
    void oneWindupResolvesOnlyOnceAndRecoveryDoesNotCatchUpMissedAttacks() {
        var cycle = new EnemyAttackCycle(behavior(EnemyBehavior.Role.VANGUARD, false), 10);
        assertFalse(cycle.begin(9)); assertTrue(cycle.begin(10)); assertFalse(cycle.begin(11));
        assertEquals(EnemyAttackCycle.Outcome.NONE, cycle.advance(29, false));
        assertEquals(EnemyAttackCycle.Outcome.IMPACT, cycle.advance(30, false));
        assertEquals(EnemyAttackCycle.Outcome.NONE, cycle.advance(30, false));
        assertFalse(cycle.begin(59)); assertTrue(cycle.begin(60));
        assertEquals(EnemyAttackCycle.Outcome.IMPACT, cycle.advance(1000, false));
        assertFalse(cycle.begin(1000)); assertTrue(cycle.begin(1030));
    }
    @Test
    void interruptionWinsAtTheImpactTickAndCannotProduceAnImmediateReplacementCast() {
        var cycle = new EnemyAttackCycle(behavior(EnemyBehavior.Role.CHANNELER, true), 0);
        assertTrue(cycle.begin(0)); assertEquals(EnemyAttackCycle.Outcome.INTERRUPTED, cycle.advance(20, true));
        assertEquals(EnemyAttackCycle.Outcome.NONE, cycle.advance(21, false)); assertFalse(cycle.begin(49)); assertTrue(cycle.begin(50));
        var heavy = new EnemyAttackCycle(behavior(EnemyBehavior.Role.VANGUARD, false), 0); heavy.begin(0);
        assertEquals(EnemyAttackCycle.Outcome.NONE, heavy.advance(1, true)); heavy.cancel(2);
        assertFalse(heavy.windingUp()); assertFalse(heavy.begin(31)); assertTrue(heavy.begin(32));
    }
    @Test
    void invalidTimingDamageAndWavePatternsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new EnemyBehavior(EnemyBehavior.Role.VANGUARD, 1, 30, 8, 3, .5, 50, 1, .2, false));
        assertThrows(IllegalArgumentException.class, () -> new EnemyBehavior(EnemyBehavior.Role.DUELIST, 20, 30, 2, 3, .5, 50, 1, .2, false));
        assertThrows(IllegalArgumentException.class, () -> new EnemyBehavior(EnemyBehavior.Role.CHANNELER, 20, 30, 8, 3, .5, 50, Double.NaN, .2, true));
        assertThrows(IllegalArgumentException.class, () -> new EncounterDefinition.Wave("saodg:ruins_enemy", 1, 20, 3, 30, 6000,
                List.of(behavior(EnemyBehavior.Role.VANGUARD, false), behavior(EnemyBehavior.Role.DUELIST, false))));
    }
}
