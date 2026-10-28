package cn.saodg.domain.encounter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SentinelCombatTest {
    private static BossDefinition definition(SentinelCadence cadence) {
        return new BossDefinition("sentinel-fixture", 320, 6, .7F, .35F, 2, 30, 3, 1200, 30, 100, 80, 60, 6, 5, 6, 1.5, cadence);
    }
    @Test void secondPhaseHasSeparateChargeWarningsAndFinalComboHasARealRecoveryWindow() {
        var cadence = new SentinelCadence(12, 2, 35, 90, true); var definition = definition(cadence);
        assertArrayEquals(new int[] {0, 1, 2, 2, 0}, java.util.stream.LongStream.range(0, 5).mapToInt(i -> cadence.kind(SentinelStages.Phase.SECOND, i)).toArray());
        assertEquals(35, cadence.recovery(SentinelStages.Phase.SECOND, 2, definition));
        assertEquals(80, cadence.recovery(SentinelStages.Phase.SECOND, 3, definition));
        assertEquals(60, cadence.recovery(SentinelStages.Phase.FINAL, 1, definition));
        assertEquals(90, cadence.recovery(SentinelStages.Phase.FINAL, 2, definition));
        assertThrows(IllegalArgumentException.class, () -> cadence.kind(SentinelStages.Phase.SEALS, 0));
        assertTrue(cadence.recovery(SentinelStages.Phase.SECOND, Long.MAX_VALUE, definition) > 0);
    }
    @Test void chargeAdvancesOnlyOnceOnEveryContiguousTickAndCannotCatchUp() {
        var charge = new SentinelCharge(100, 12, 6);
        assertEquals(SentinelCharge.Outcome.NONE, charge.advance(99).outcome());
        for (int i = 0; i < 12; i++) {
            var step = charge.advance(100 + i);
            assertEquals(i == 11 ? SentinelCharge.Outcome.FINISHED : SentinelCharge.Outcome.MOVED, step.outcome());
            assertEquals(i * .5, step.from(), 1.0E-8); assertEquals((i + 1) * .5, step.to(), 1.0E-8);
            assertEquals(SentinelCharge.Outcome.NONE, charge.advance(100 + i).outcome());
        }
        assertEquals(SentinelCharge.Outcome.NONE, charge.advance(200).outcome());
        var missed = new SentinelCharge(50, 12, 6); missed.advance(50);
        var cancelled = missed.advance(52); assertEquals(SentinelCharge.Outcome.CANCELLED, cancelled.outcome());
        assertEquals(.5, cancelled.to(), 1.0E-8); assertEquals(SentinelCharge.Outcome.CANCELLED, missed.advance(51).outcome());
        var stopped = new SentinelCharge(70, 12, 6); stopped.cancel(); assertEquals(SentinelCharge.Outcome.CANCELLED, stopped.advance(70).outcome());
    }
    @Test void shapesMatchTheirFixedWarningAndDoNotExtendBehindTheSweptSegment() {
        var cadence = new SentinelCadence(12, 2, 35, 90); var definition = definition(cadence);
        double angle = Math.acos(.35);
        assertTrue(cadence.contains(0, Math.cos(angle) * 6, Math.sin(angle) * 6, 1, 0, definition));
        assertFalse(cadence.contains(0, Math.cos(angle + .01) * 6, Math.sin(angle + .01) * 6, 1, 0, definition));
        assertFalse(cadence.contains(0, -1, 0, 1, 0, definition)); assertTrue(cadence.contains(0, 0, 0, 1, 0, definition));
        assertTrue(cadence.contains(1, 0, 5, 0, 1, definition)); assertFalse(cadence.contains(1, 0, 5.01, 0, 1, definition));
        assertTrue(SentinelCadence.chargeContains(1.5, 6, 0, 2, 6, 1.5));
        assertFalse(SentinelCadence.chargeContains(1.51, 6, 0, 1, 6, 1.5));
        assertFalse(SentinelCadence.chargeContains(0, -.01, 0, 1, 6, 1.5));
        assertFalse(SentinelCadence.chargeContains(0, 6.01, 0, 1, 6, 1.5));
        assertFalse(cadence.contains(0, Double.NaN, 0, 1, 0, definition));
    }
    @Test void dataBoundsPreventInstantMovementAndLegacyDefinitionsKeepSingleCharges() {
        assertThrows(IllegalArgumentException.class, () -> new SentinelCharge(0, 6, 7));
        assertThrows(IllegalArgumentException.class, () -> new SentinelCharge(Long.MAX_VALUE - 2, 12, 6));
        assertThrows(IllegalArgumentException.class, () -> new SentinelCadence(5, 2, 35, 90));
        assertThrows(IllegalArgumentException.class, () -> new SentinelCadence(12, 4, 35, 90));
        assertThrows(IllegalArgumentException.class, () -> new SentinelCadence(12, 2, 9, 90));
        var legacy = new BossDefinition("legacy", 320, 6, .7F, .35F, 2, 30, 3, 1200, 30, 100, 80, 60, 6, 5, 6, 1.5);
        assertEquals(1, legacy.cadence().secondCharges()); assertFalse(legacy.cadence().targetedSlam());
    }
}
