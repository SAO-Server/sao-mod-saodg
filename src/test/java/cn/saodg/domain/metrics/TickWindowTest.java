package cn.saodg.domain.metrics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TickWindowTest {
    @Test void boundedWindowEvictsOldSpikesAndReportsNearestRankPercentiles() {
        var window = new TickWindow(100); window.add(1_000_000_000);
        for (int value = 1; value <= 100; value++) { window.add(value * 1_000_000L); }
        var summary = window.snapshot();
        assertEquals(100, summary.samples()); assertEquals(50.5, summary.meanMs());
        assertEquals(50, summary.p50Ms()); assertEquals(95, summary.p95Ms()); assertEquals(99, summary.p99Ms()); assertEquals(100, summary.maxMs());
    }
    @Test void startupPlaceholdersAreNotReportedAsFastTicksAndInputsStayUnchanged() {
        long[] server = {0, 1_000_000, 0, 3_000_000}; long[] before = server.clone();
        var summary = TickWindow.summarize(server, true); assertEquals(2, summary.samples()); assertEquals(2, summary.meanMs());
        assertArrayEquals(before, server); assertEquals(0, new TickWindow(2).snapshot().samples());
        var zero = new TickWindow(1); zero.add(0); assertEquals(1, zero.snapshot().samples());
        assertThrows(IllegalArgumentException.class, () -> zero.add(-1));
        assertThrows(IllegalArgumentException.class, () -> new TickWindow(0));
    }
}
