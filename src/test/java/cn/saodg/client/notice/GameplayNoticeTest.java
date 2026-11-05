package cn.saodg.client.notice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GameplayNoticeTest {
    @Test void eventAndSecretCompletionMessagesHaveVisiblePoliciesAndRetainActionInstructions() {
        for (String key : new String[] {"saodg.event.pending", "saodg.event.completed", "saodg.event.fleet", "saodg.event.guard", "saodg.event.whisper", "saodg.secret.room_complete"}) {
            var policy = NotificationPolicy.forKey(key);
            assertNotNull(policy, key); assertFalse(policy.silent(), key); assertTrue(policy.keepChat(), key);
        }
        var queue = new TransientNoticeQueue<String>();
        var event = NotificationPolicy.forKey("saodg.event.pending");
        var clear = NotificationPolicy.forKey("saodg.room.completed");
        queue.offer(new TransientNoticeQueue.Notice<>(event.group(), event.priority(), 5200, "event instructions"), 0);
        queue.offer(new TransientNoticeQueue.Notice<>(clear.group(), clear.priority(), 3400, "room cleared"), 1);
        assertEquals("event instructions", queue.active(2).notice().value());
    }
    @Test void changingInstanceDiscardsActiveAndPendingCardsButSameInstanceUpdatesPreserveThem() {
        var queue = new TransientNoticeQueue<String>();
        var first = java.util.UUID.randomUUID();
        queue.context(first);
        queue.offer(new TransientNoticeQueue.Notice<>("boss", 3, 5000, "old boss"), 0);
        queue.offer(new TransientNoticeQueue.Notice<>("progress", 1, 5000, "old room"), 1);
        queue.context(first);
        assertEquals("old boss", queue.active(2).notice().value());
        assertEquals(1, queue.pendingCount());
        queue.context(java.util.UUID.randomUUID());
        assertNull(queue.active(3));
        assertEquals(0, queue.pendingCount());
        queue.offer(new TransientNoticeQueue.Notice<>("progress", 1, 5000, "new run"), 4);
        queue.context(null);
        assertNull(queue.active(5));
        assertEquals(0, queue.pendingCount());
    }

    @Test void actionableInvitationsRecoveryAndForeignMessagesRemainInChat() {
        for (String key : new String[]{"saodg.party.received", "saodg.reward.offer", "saodg.native_xp.pending", "saodg.item_return.pending_count", "chat.type.text", "othermod.room.completed"}) {
            assertNull(NotificationPolicy.forKey(key), key);
        }
        assertTrue(NotificationPolicy.forKey("saodg.boss.ready").keepChat());
        assertTrue(NotificationPolicy.forKey("saodg.settlement.begin").keepChat());
        assertTrue(NotificationPolicy.forKey("saodg.run.failed").keepChat());
        assertTrue(NotificationPolicy.forKey("saodg.encounter.fixed").silent());
    }

    @Test void hudAlreadyShowsRoutineChangesButCriticalTransitionsRemainVisible() {
        for (String key : new String[]{"saodg.room.discovered", "saodg.lobby.ready", "saodg.lobby.changed"}) {
            assertTrue(NotificationPolicy.forKey(key).silent(), key);
        }
        for (String key : new String[]{"saodg.route.key_earned", "saodg.route.opened", "saodg.encounter.blood_round",
                "saodg.boss.ready", "saodg.run.member_died", "saodg.run.failed", "saodg.settlement.begin"}) {
            assertFalse(NotificationPolicy.forKey(key).silent(), key);
        }
        assertNull(NotificationPolicy.forKey("saodg.native_xp.spectator_wait"));
        assertNull(NotificationPolicy.forKey("saodg.native_xp.conflict"));
    }

    @Test void adjacentClearAndKeyEventsCoalesceRatherThanBuildingAChatSizedBacklog() {
        var queue = new TransientNoticeQueue<String>();
        queue.offer(new TransientNoticeQueue.Notice<>("progress", 1, 1000, "clear"), 100);
        queue.offer(new TransientNoticeQueue.Notice<>("progress", 1, 1000, "key"), 110);
        assertEquals("key", queue.active(120).notice().value());
        assertEquals(0, queue.pendingCount());
        assertNull(queue.active(1110));
    }

    @Test void routineWaveInformationCannotOverwriteTheMinibossWarning() {
        var queue = new TransientNoticeQueue<String>();
        queue.offer(new TransientNoticeQueue.Notice<>("miniboss", 2, 1000, "chieftain"), 0);
        queue.offer(new TransientNoticeQueue.Notice<>("battle", 1, 1000, "wave"), 1);
        assertEquals("chieftain", queue.active(2).notice().value());
        assertEquals("wave", queue.active(1000).notice().value());
    }

    @Test void queueIsBoundedAndRunTransitionsCanDiscardStaleNotices() {
        var queue = new TransientNoticeQueue<String>();
        queue.offer(new TransientNoticeQueue.Notice<>("boss", 3, 1000, "boss"), 0);
        for (int i = 0; i < 30; i++) { queue.offer(new TransientNoticeQueue.Notice<>("progress" + i, 0, 1000, "room" + i), 1); }
        assertEquals(3, queue.pendingCount());
        assertEquals("boss", queue.active(2).notice().value());
        queue.clear(); assertNull(queue.active(3)); assertEquals(0, queue.pendingCount());
    }
}
