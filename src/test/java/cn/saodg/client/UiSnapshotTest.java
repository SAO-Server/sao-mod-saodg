package cn.saodg.client;

import cn.saodg.client.view.UiData;
import cn.saodg.client.view.UiMessages;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UiSnapshotTest {
    @AfterEach void clear() { UiMessages.clear(); }

    @Test void snapshotDetachesAllNestedDataAndRetainsNewFeatureAndUnknownFields() {
        var root = new CompoundTag(); var run = new CompoundTag(); var room = new CompoundTag();
        room.putString("objective", "saodg.objective.event_boon"); room.putString("console_step", "saodg.console.accelerating");
        room.putIntArray("controls", new int[] {1, 1, 0}); room.putInt("secrets_found", 2);
        run.put("room_objective", room); run.putString("future_field", "retained");
        var highlights = new ListTag(); var enemy = new CompoundTag(); enemy.putDouble("max_x", 256); highlights.add(enemy);
        run.put("enemy_highlights", highlights); root.put("run", run);
        var snapshot = new UiData(root); root.remove("run"); room.putString("objective", "changed");
        assertEquals("saodg.objective.event_boon", snapshot.child("run").child("room_objective").text("objective"));
        assertEquals("saodg.console.accelerating", snapshot.child("run").child("room_objective").text("console_step"));
        assertEquals("retained", snapshot.child("run").text("future_field"));
        var array = snapshot.child("run").child("room_objective").integers("controls"); array[0] = 9;
        snapshot.copy().getCompound("run").remove("room_objective");
        assertEquals(1, snapshot.child("run").child("room_objective").integers("controls")[0]);
        assertEquals(256, snapshot.child("run").rows("enemy_highlights").get(0).decimal("max_x"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.child("run").rows("enemy_highlights").clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.keys().clear());
    }

    @Test void snapshotsRemainIndependentAcrossRemovalAndDisconnect() {
        var root = new CompoundTag(); root.putUUID("notification_context", UUID.randomUUID()); root.putBoolean("operator", true);
        var before = new UiData(root); root.remove("operator"); var after = new UiData(root);
        root.getAllKeys().clear();
        assertTrue(before.flag("operator")); assertFalse(after.has("operator"));
        assertTrue(after.has("notification_context")); assertTrue(new UiData(root).empty());
    }

    @Test void messageObservationsKeepReceivedTextAndNeverCaptureOtherChatOrOverlay() {
        UiMessages.receive(Component.translatable("chat.type.text", "A", "saodg.secret.clue.fake"), false, 0);
        UiMessages.receive(Component.translatable("saodg.secret.clue.lanterns"), true, 0);
        UiMessages.receive(Component.translatable("saodg.secret.clue.lanterns").withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/help"))), false, 0);
        assertTrue(UiMessages.read().isEmpty());
        var nested = Component.literal("original");
        var body = Component.translatable("saodg.secret.recall_header", nested, 1, 2);
        UiMessages.receive(body, false, 42); nested.append("changed");
        var message = UiMessages.read().get(0);
        assertEquals(42, message.receivedAt());
        assertFalse(Component.Serializer.toJson(message.body()).contains("changed"));
        var detached = message.body(); detached.getSiblings().add(Component.literal("external"));
        assertFalse(Component.Serializer.toJson(message.body()).contains("external"));
    }

    @Test void dedicatedNoticesAndNewRoomGuidesReachTheJournalWithoutChatCallbacks() {
        var first = UUID.randomUUID();
        UiMessages.receiveScoped(first, Component.translatable("saodg.event.pending", 3, "低语", "必做"), 10);
        UiMessages.receive(Component.translatable("saodg.room.guide.header", 3, "战斗区域"), false, 11);
        UiMessages.receive(Component.translatable("saodg.room.guide.combat"), false, 12);
        assertEquals(3, UiMessages.read().size());
        assertEquals("saodg.event.pending", UiMessages.read().get(0).key());
        assertEquals("saodg.room.guide.combat", UiMessages.read().get(2).key());
        UiMessages.receiveScoped(UUID.randomUUID(), Component.translatable("saodg.secret.room_complete", 1, 2), 20);
        assertEquals(1, UiMessages.read().size());
        assertEquals(20, UiMessages.read().get(0).receivedAt());
    }

    @Test void messagesAreBoundedAndClearedOnInstanceChanges() {
        var first = UUID.randomUUID(); UiMessages.context(first);
        for (int i = 0; i < 70; i++) { UiMessages.receive(Component.translatable("saodg.event.pending", i), false, i); }
        assertEquals(64, UiMessages.read().size()); assertEquals(6, UiMessages.read().get(0).receivedAt());
        UiMessages.context(first); assertEquals(64, UiMessages.read().size());
        UiMessages.context(UUID.randomUUID()); assertTrue(UiMessages.read().isEmpty());
        UiMessages.receive(Component.translatable("saodg.secret.room_complete", 1, 2), false, 71);
        assertEquals("saodg.secret.room_complete", UiMessages.read().get(0).key());
        UiMessages.clear(); assertTrue(UiMessages.read().isEmpty());
    }
}
