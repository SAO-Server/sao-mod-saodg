package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DungeonWorldDataTest {
    @TempDir Path data;

    private Path journal() { return data.resolve("saodg/state.nbt"); }

    private DungeonWorldData idleWorld() throws IOException {
        var world = new DungeonWorldData(data);
        var slots = new ListTag();
        for (int i = 0; i < 4; i++) {
            var slot = new CompoundTag();
            slot.putInt("slot", i);
            slot.putString("state", "FREE");
            slots.add(slot);
        }
        world.state().put("slots", slots);
        world.checkpoint();
        return world;
    }

    @Test void unchangedTimerSkipsBothFilesAndMirrorButExplicitBarrierStillWrites() throws Exception {
        var world = idleWorld();
        var state = world.state();
        long revision = state.getLong("revision");
        var current = Files.readAllBytes(journal());
        var previous = Files.readAllBytes(data.resolve("saodg/state.nbt.previous"));
        world.setDirty(false);
        for (int i = 0; i < 10; i++) {
            // The runtime builds fresh containers on every tick that reaches the timer.
            for (String key : new String[] {"slots", "returns", "runs", "rewards", "outbox"}) {
                state.put(key, state.get(key).copy());
            }
            assertFalse(world.periodicCheckpoint());
        }
        assertFalse(world.isDirty());
        assertEquals(revision, state.getLong("revision"));
        assertArrayEquals(current, Files.readAllBytes(journal()));
        assertArrayEquals(previous, Files.readAllBytes(data.resolve("saodg/state.nbt.previous")));
        world.checkpoint();
        assertTrue(world.isDirty());
        assertEquals(revision + 1, new ShardedNbtStore(journal()).load().getLong("revision"));
        assertEquals(revision, new AtomicNbtStore(data.resolve("saodg/state.nbt.previous")).load()
                .getCompound("state").getLong("revision"));
    }

    @Test void changedCoreAndNestedValuesSurviveRestartAndFirstCheckpointIsForced() throws Exception {
        var world = idleWorld();
        var nested = new CompoundTag();
        world.state().put("progress", nested);
        assertTrue(world.periodicCheckpoint());
        nested.putInt("room", 3);
        assertTrue(world.periodicCheckpoint());
        assertFalse(world.periodicCheckpoint());
        var reopened = new DungeonWorldData(data);
        assertEquals(3, reopened.state().getCompound("progress").getInt("room"));
        assertTrue(reopened.periodicCheckpoint());
        assertFalse(reopened.periodicCheckpoint());
        reopened.state().remove("progress");
        assertTrue(reopened.periodicCheckpoint());
        assertFalse(new DungeonWorldData(data).state().contains("progress"));
    }

    @Test void runsPendingReturnsAndUnavailableSlotsNeverSkipTheTimer() throws Exception {
        var world = idleWorld();
        for (String key : new String[] {"runs", "returns"}) {
            var record = new CompoundTag();
            record.putUUID("id", UUID.randomUUID());
            var list = world.state().getList(key, Tag.TAG_COMPOUND);
            list.add(record);
            assertTrue(world.periodicCheckpoint());
            assertTrue(world.periodicCheckpoint());
            list.clear();
        }
        var slot = world.state().getList("slots", Tag.TAG_COMPOUND).getCompound(2);
        slot.putString("state", "QUARANTINED");
        assertTrue(world.periodicCheckpoint());
        assertTrue(world.periodicCheckpoint());
        slot.putString("state", "FREE");
        assertTrue(world.periodicCheckpoint());
        assertFalse(world.periodicCheckpoint());
    }

    @Test void replacingHistoryRowsRotatesBothGenerationsAndReclaimsOnlyObsoleteShards() throws Exception {
        var world = idleWorld();
        var facts = world.state().getList("outbox", Tag.TAG_COMPOUND);
        var row = new CompoundTag();
        row.putUUID("id", UUID.randomUUID());
        facts.add(row);
        assertTrue(world.periodicCheckpoint());
        assertTrue(world.periodicCheckpoint());
        assertFalse(world.periodicCheckpoint());
        var changed = row.copy();
        changed.putInt("attempts", 1);
        facts.set(0, changed);
        assertTrue(world.periodicCheckpoint());
        assertEquals(1, new DungeonWorldData(data).state().getList("outbox", Tag.TAG_COMPOUND)
                .getCompound(0).getInt("attempts"));
        Path shards = data.resolve("saodg/state-shards");
        try (var files = Files.list(shards)) { assertEquals(2, files.count()); }
        assertTrue(world.periodicCheckpoint());
        try (var files = Files.list(shards)) { assertEquals(1, files.count()); }
        assertFalse(world.periodicCheckpoint());
        facts.clear();
        assertTrue(world.periodicCheckpoint());
        assertTrue(new DungeonWorldData(data).state().getList("outbox", Tag.TAG_COMPOUND).isEmpty());
    }

    @Test void aMissingGenerationCannotBeMistakenForAnIdleCheckpoint() throws Exception {
        var world = idleWorld();
        for (Path path : new Path[] {journal(), data.resolve("saodg/state.nbt.previous")}) {
            Files.delete(path);
            assertTrue(world.periodicCheckpoint());
            assertTrue(Files.isRegularFile(path));
            assertEquals(world.state(), new ShardedNbtStore(journal()).load());
            assertFalse(world.periodicCheckpoint());
        }
    }

    @Test void migrationPublishesBeforeAnyIdleSkipAndKeepsTheOriginalGeneration() throws Exception {
        var legacy = idleWorld().state().copy();
        legacy.putInt("schema_version", 1);
        new AtomicNbtStore(journal()).save(legacy);
        var reopened = new DungeonWorldData(data);
        assertTrue(reopened.periodicCheckpoint());
        assertEquals(legacy, new AtomicNbtStore(data.resolve("saodg/state.nbt.previous")).load());
        assertEquals(DungeonWorldData.SCHEMA, new ShardedNbtStore(journal()).load().getInt("schema_version"));
        assertTrue(reopened.periodicCheckpoint());
        assertFalse(reopened.periodicCheckpoint());
    }

    @Test void failedPublishFreezesEvenIfMemoryIsRestoredToLastGoodState() throws Exception {
        var world = idleWorld();
        var before = world.state().copy();
        Files.createDirectory(data.resolve("saodg/state.nbt.tmp"));
        world.state().putLong("last_dimension_number", 1);
        assertThrows(IOException.class, world::periodicCheckpoint);
        assertFalse(world.healthy());
        assertEquals(before, new ShardedNbtStore(journal()).load());
        world.state().remove("last_dimension_number");
        world.state().putLong("revision", before.getLong("revision"));
        assertThrows(IOException.class, world::periodicCheckpoint);
        assertThrows(IOException.class, world::checkpoint);
        Files.delete(data.resolve("saodg/state.nbt.tmp"));
        var recovered = new DungeonWorldData(data);
        assertTrue(recovered.periodicCheckpoint());
        assertFalse(recovered.periodicCheckpoint());
    }
}
