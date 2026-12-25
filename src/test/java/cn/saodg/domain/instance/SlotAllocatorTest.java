package cn.saodg.domain.instance;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static cn.saodg.domain.instance.SlotAllocator.State.*;
import static org.junit.jupiter.api.Assertions.*;

class SlotAllocatorTest {
    @Test void unavailableSlotsExplainTheBlockerWithoutReleasingQuarantines() {
        var allocator = new SlotAllocator();
        assertEquals(SlotAllocator.Availability.AVAILABLE, allocator.availability(2));
        var active = allocator.reserve(UUID.randomUUID(), 1);
        assertEquals(SlotAllocator.Availability.CONCURRENT_LIMIT, allocator.availability(1));
        allocator.transition(active.slot(), active.runId(), CLEANING);
        for (int i = 1; i < SlotAllocator.CAPACITY; i++) {
            if (i == 9995) { assertTrue(allocator.hasBackgroundCapacity(2)); }
            if (i == 9996) {
                assertFalse(allocator.hasBackgroundCapacity(2));
                assertEquals(SlotAllocator.Availability.AVAILABLE, allocator.availability(2));
            }
            allocator.restore(new SlotAllocator.Lease(i, UUID.randomUUID(), CLEANING));
        }
        assertEquals(SlotAllocator.Availability.NO_FREE_SLOT, allocator.availability(2));
        allocator.transition(active.slot(), active.runId(), QUARANTINED);
        var before = allocator.snapshot();
        assertEquals(SlotAllocator.Availability.QUARANTINED, allocator.availability(2));
        assertThrows(IllegalStateException.class, () -> allocator.reserve(UUID.randomUUID(), 2));
        assertEquals(before, allocator.snapshot());
    }

    @Test void fourLegacyQuarantinesLeaveRoomForRecoveryAndNewTeams() {
        var allocator = new SlotAllocator();
        for (int i = 0; i < 4; i++) {
            allocator.restore(new SlotAllocator.Lease(i, UUID.randomUUID(), QUARANTINED));
        }
        assertEquals(9996, allocator.freeCount());
        assertEquals(4, allocator.snapshot().size());
        var pending = allocator.reserve(UUID.randomUUID(), 2);
        assertEquals(4, pending.slot());
        allocator.transition(4, pending.runId(), CLEANING);
        assertEquals(5, allocator.reserve(UUID.randomUUID(), 2).slot());
        assertEquals(6, allocator.reserve(UUID.randomUUID(), 2).slot());
        assertEquals(SlotAllocator.Availability.CONCURRENT_LIMIT, allocator.availability(2));
        allocator.transition(4, pending.runId(), FREE);
        assertEquals(4, allocator.reserve(UUID.randomUUID(), 3).slot());
        for (int i = 0; i < 4; i++) { assertEquals(QUARANTINED, allocator.lease(i).state()); }
        assertThrows(IllegalArgumentException.class, () -> new SlotAllocator.Lease(10000, null, FREE));
    }

    @Test
    void concurrentOwnersNeverShareAndFiftyCyclesReleaseCleanly() {
        var allocator = new SlotAllocator();
        for (int cycle = 0; cycle < 50; cycle++) {
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            var first = allocator.reserve(a, 2); var second = allocator.reserve(b, 2);
            assertNotEquals(first.slot(), second.slot());
            assertThrows(IllegalStateException.class, () -> allocator.reserve(UUID.randomUUID(), 2));
            assertThrows(SecurityException.class, () -> allocator.transition(first.slot(), b, ACTIVE));
            for (var lease : new SlotAllocator.Lease[] {first, second}) {
                allocator.transition(lease.slot(), lease.runId(), ACTIVE);
                assertThrows(IllegalStateException.class, () -> allocator.transition(lease.slot(), lease.runId(), FREE));
                allocator.transition(lease.slot(), lease.runId(), CLEANING);
                allocator.transition(lease.slot(), lease.runId(), FREE);
            }
            assertTrue(allocator.snapshot().values().stream().allMatch(l -> l.state() == FREE));
        }
    }
    @Test
    void quarantinePersistsAndIsNeverReallocated() {
        var allocator = new SlotAllocator(); UUID owner = UUID.randomUUID();
        var lease = allocator.reserve(owner, 2);
        var quarantined = allocator.transition(lease.slot(), owner, QUARANTINED);
        var restored = new SlotAllocator(); restored.restore(quarantined);
        assertNotEquals(lease.slot(), restored.reserve(UUID.randomUUID(), 2).slot());
        assertThrows(IllegalStateException.class, () -> restored.transition(lease.slot(), owner, FREE));
    }
}
