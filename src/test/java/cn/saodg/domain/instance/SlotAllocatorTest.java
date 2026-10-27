package cn.saodg.domain.instance;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static cn.saodg.domain.instance.SlotAllocator.State.*;
import static org.junit.jupiter.api.Assertions.*;

class SlotAllocatorTest {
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
