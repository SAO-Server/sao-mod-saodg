package cn.saodg.domain.puzzle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ContactorTest {
    private final UUID solver = new UUID(0, 1), engineer = new UUID(0, 2);
    @Test void publicGuidanceFollowsRealInterlocksWaitBoundariesAndRestart() {
        var p = new PuzzleProgress("circuit", 8, 1);
        assertEquals(2, p.nextContactor(0));
        assertEquals("saodg.guide.circuit.open_delta", p.contactorGuidance(0));
        p.interact(2, solver, 0); assertEquals(1, p.nextContactor(0));
        assertEquals("saodg.guide.circuit.close_star", p.contactorGuidance(0));
        p.interact(1, solver, 1); assertEquals(3, p.nextContactor(1));
        assertEquals("saodg.guide.circuit.optional", p.contactorGuidance(1));
        p.startMotor(engineer, 10); assertEquals(-1, p.nextContactor(109));
        assertEquals("saodg.puzzle.motor_accelerating", p.contactorGuidance(109));
        assertEquals(1, p.nextContactor(110));
        assertEquals("saodg.guide.circuit.open_star", p.contactorGuidance(110));
        p.interact(1, engineer, 110); assertEquals(-1, p.nextContactor(119));
        assertEquals("saodg.puzzle.motor_gap", p.contactorGuidance(119));
        assertEquals(2, p.nextContactor(120));
        assertEquals("saodg.guide.circuit.close_delta", p.contactorGuidance(120));
        p.interact(0, engineer, 120); assertEquals(1, p.nextContactor(120));
        p.interact(2, engineer, 121); assertEquals(2, p.nextContactor(121));
        p.interact(2, engineer, 122); p.interact(1, engineer, 123);
        assertEquals(3, p.nextContactor(123));
        p.startMotor(engineer, 124); assertEquals(-1, p.nextContactor(223));
        assertEquals(1, p.nextContactor(224)); p.interact(1, engineer, 224);
        p.interact(2, engineer, 234); assertEquals(-1, p.nextContactor(234));
        assertEquals("saodg.guide.circuit.done", p.contactorGuidance(234));
        assertEquals(-1, new PuzzleProgress("flow", 8, 1).nextContactor(0));
    }
    private PuzzleProgress prepared() {
        var p = new PuzzleProgress("circuit", 8, 2);
        p.interact(2, solver, 0); assertTrue(p.interact(1, solver, 1)); return p;
    }
    @Test void supplyIsIsolatedAndStarDeltaAreInterlockedBeforeClear() {
        var p = new PuzzleProgress("circuit", 8, 1); long r = p.revision();
        p.interact(0, solver, 0); p.interact(1, solver, 1);
        assertEquals(r, p.revision()); assertEquals(List.of(0, 0, 1), p.controlValues());
        assertFalse(p.completed()); assertFalse(p.shortCircuited());
        p.interact(2, solver, 2); assertTrue(p.interact(1, solver, 3));
        assertTrue(p.completed()); assertFalse(p.motorStarted()); assertEquals(Set.of(solver), p.contributors());
        p.interact(1, solver, 4); assertFalse(p.canStartMotor());
        assertEquals("saodg.puzzle.motor_stopped", p.motorStatus(4));
        p.interact(1, solver, 5); assertTrue(p.canStartMotor());
        assertEquals("saodg.puzzle.motor_ready", p.motorStatus(5));
    }
    @Test void accelerationAndBreakBeforeMakeEnforceExactTickBoundaries() {
        var p = prepared(); assertTrue(p.startMotor(engineer, 10)); long r = p.revision();
        p.interact(1, engineer, 109); p.interact(2, engineer, 110); assertEquals(r, p.revision());
        assertEquals(1, p.remainingTicks(109)); p.interact(1, engineer, 110);
        p.interact(2, engineer, 119); assertFalse(p.circuitBonusCompleted());
        assertEquals(1, p.remainingTicks(119)); p.interact(2, engineer, 120);
        assertTrue(p.circuitBonusCompleted()); assertEquals(Set.of(solver), p.contributors());
        assertEquals(Set.of(engineer), p.bonusContributors());
        r = p.revision(); p.reset(); p.interact(0, solver, 500); assertFalse(p.startMotor(solver, 500));
        assertEquals(r, p.revision());
    }
    @Test void stoppingDuringAccelerationReturnsToReadyWithoutReusingTheOldDeadline() {
        var p = prepared();
        assertTrue(p.startMotor(engineer, 10));
        p.interact(0, engineer, 90);
        assertFalse(p.motorStarted());
        assertEquals(List.of(0, 1, 0), p.controlValues());
        assertTrue(p.canStartMotor());
        assertEquals("saodg.puzzle.motor_ready", p.motorStatus(90));
        assertEquals(0, p.remainingTicks(90));
        assertEquals(Set.of(solver), p.contributors());
        assertTrue(p.bonusContributors().isEmpty());

        p.interact(0, solver, 95);
        assertTrue(p.motorStarted());
        assertFalse(p.advance(110));
        assertEquals(85, p.remainingTicks(110));
        assertTrue(p.advance(195));
        p.interact(1, solver, 195);
        p.interact(2, solver, 205);
        assertTrue(p.circuitBonusCompleted());
        assertEquals(Set.of(solver), p.bonusContributors());
    }
    @Test void stopPreservesClearButRequiresFreshStarAcceleration() {
        var p = prepared(); p.startMotor(engineer, 10); p.interact(1, engineer, 110);
        p.interact(0, engineer, 111); assertTrue(p.completed()); assertFalse(p.circuitBonusCompleted());
        assertFalse(p.motorStarted());
        assertEquals("saodg.puzzle.motor_stopped", p.motorStatus(111));
        p.interact(2, engineer, 121); assertFalse(p.canStartMotor()); p.interact(0, engineer, 122);
        assertEquals(0, p.controlValues().get(0)); p.interact(2, engineer, 123); p.interact(1, engineer, 124);
        assertEquals("saodg.puzzle.motor_ready", p.motorStatus(124));
        assertTrue(p.startMotor(engineer, 125)); p.interact(1, engineer, 224);
        assertEquals(1, p.controlValues().get(1)); p.interact(1, engineer, 225); p.interact(2, engineer, 235);
        assertTrue(p.circuitBonusCompleted()); assertFalse(p.failureRecorded());
    }
    @Test void invalidStartAndInputCannotForgeState() {
        var p = prepared(); long r = p.revision(); assertFalse(p.startMotor(null, 1)); assertFalse(p.startMotor(engineer, -1));
        p.interact(-1, engineer, 2); p.interact(3, engineer, 2); p.interact(0, null, 2);
        assertEquals(r, p.revision());
    }
    @Test void resettingUnsolvedBoardRestoresDeenergizedDeltaPreset() {
        var p = new PuzzleProgress("circuit", 8, 1); p.interact(2, solver, 0); p.reset();
        assertEquals(List.of(0, 0, 1), p.controlValues()); assertFalse(p.completed());
    }
    @Test void readinessNotificationsAreEmittedOnceAtEachDeadline() {
        var p = prepared(); p.startMotor(engineer, 10);
        assertFalse(p.advance(109)); assertTrue(p.advance(110)); assertFalse(p.advance(111));
        p.interact(1, engineer, 112);
        assertFalse(p.advance(121)); assertTrue(p.advance(122)); assertFalse(p.advance(123));
    }
    @Test void arbitraryOperationsNeverCloseStarAndDeltaTogetherOrEnergizeBeforeClear() {
        var random = new Random(42);
        for (int n = 0; n < 100; n++) {
            var p = new PuzzleProgress("circuit", n, 2);
            for (int tick = 0; tick < 1000; tick++) {
                if (random.nextInt(10) == 0) { p.startMotor(engineer, tick); }
                else { p.interact(random.nextInt(3), engineer, tick); }
                var c = p.controlValues(); assertFalse(c.get(1) == 1 && c.get(2) == 1);
                assertEquals(c.get(0) == 1, p.motorStarted());
                assertTrue(p.completed() || c.get(0) == 0); assertFalse(p.shortCircuited());
            }
        }
    }
}
