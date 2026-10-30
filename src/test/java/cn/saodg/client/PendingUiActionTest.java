package cn.saodg.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PendingUiActionTest {
    @Test void repeatedIdenticalFailuresStillSendAnAcknowledgement() {
        var stream = java.util.UUID.randomUUID();
        var before = new net.minecraft.nbt.CompoundTag();
        before.putString("notice", "saodg.error.slots_quarantined"); before.putLong("action_ack", 2);
        var after = before.copy(); after.putLong("action_ack", 4);
        var update = cn.saodg.platform.forge.network.StateUpdate.diff(stream, 3, false, false, before, after);
        assertNotNull(update);
        var pending = new PendingUiAction(); pending.begin(4, "START", 0);
        pending.acknowledge(update.changed().getLong("action_ack"));
        assertFalse(pending.waiting());
        assertFalse(update.changed().contains("notice"));
    }

    @Test void oldSnapshotsCannotAcknowledgeOrRepeatAStart() {
        var pending = new PendingUiAction();
        assertTrue(pending.begin(3, "START", 100));
        pending.acknowledge(2);
        assertTrue(pending.waiting());
        assertFalse(pending.begin(4, "START", 200));
        assertFalse(pending.timedOut(10099));
        assertTrue(pending.timedOut(10100));
        assertTrue(pending.waiting()); // Timeout allows refresh, never an automatic second start.
        pending.acknowledge(3);
        assertFalse(pending.waiting());
        assertTrue(pending.begin(5, "READY", 10200));
        pending.clear(); assertFalse(pending.waiting());
    }
}
