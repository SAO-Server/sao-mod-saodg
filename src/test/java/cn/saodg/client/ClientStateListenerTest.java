package cn.saodg.client;

import cn.saodg.platform.forge.network.StateUpdate;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientStateListenerTest {
    @Test
    void listenerSeesAcceptedUpdatesAndDisconnectWithoutMutatingTheProjection() {
        ClientState.clear();
        var revisions = new ArrayList<Long>();
        Runnable listener = () -> revisions.add(ClientState.revision());
        ClientState.addStateListener(listener);
        ClientState.addStateListener(listener);
        try {
            var stream = UUID.randomUUID();
            var first = new CompoundTag();
            first.putInt("counter", 1);
            var full = new StateUpdate(stream, -1, 1, true, false, first, List.of());
            ClientState.accept(full);
            ClientState.accept(full);
            var detached = ClientState.snapshot();
            detached.putInt("counter", 99);
            assertEquals(1, ClientState.snapshot().getInt("counter"));

            var second = new CompoundTag();
            second.putInt("counter", 2);
            ClientState.accept(new StateUpdate(stream, 1, 2, false, false, second, List.of()));
            assertEquals(2, ClientState.snapshot().getInt("counter"));
            ClientState.clear();
            assertTrue(ClientState.snapshot().isEmpty());
            assertEquals(List.of(1L, 2L, 0L), revisions);
        } finally {
            ClientState.removeStateListener(listener);
            ClientState.clear();
        }
        assertEquals(List.of(1L, 2L, 0L), revisions);
    }
}
