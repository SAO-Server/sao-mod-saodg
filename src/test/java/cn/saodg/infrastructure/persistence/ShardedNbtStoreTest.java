package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ShardedNbtStoreTest {
    @TempDir Path directory;

    @Test void migratesLegacyAndReopensMoreThanTenThousandRecords() throws Exception {
        Path path = directory.resolve("state.nbt");
        var legacy = new CompoundTag(); legacy.putInt("schema_version", 5);
        var rows = new ListTag();
        for (int i = 0; i < 10037; i++) { var row = new CompoundTag(); row.putInt("number", i); rows.add(row); }
        legacy.put("rewards", rows);
        new AtomicNbtStore(path).save(legacy);
        var store = new ShardedNbtStore(path);
        assertEquals(legacy, store.load());
        store.save(legacy);
        assertEquals(legacy, new ShardedNbtStore(path).load());
        var changed = legacy.copy(); changed.getList("rewards", 10).getCompound(17).putInt("number", -1);
        long before; try (var files = Files.list(directory.resolve("state-shards"))) { before = files.count(); }
        store.save(changed);
        try (var files = Files.list(directory.resolve("state-shards"))) { assertEquals(before + 1, files.count()); }
        assertEquals(changed, new ShardedNbtStore(path).load());
    }

    @Test void immutableRowsReuseFingerprintsAndOnlyChangedChunkIsEncoded() throws Exception {
        var store = new ShardedNbtStore(directory.resolve("state.nbt"), true);
        var state = new CompoundTag(); var rows = new ListTag();
        for (int i = 0; i < 600; i++) { var row = new CompoundTag(); row.putInt("number", i); rows.add(row); }
        state.put("rewards", rows); store.save(state); assertEquals(3, store.fingerprintCount());
        store.save(state); assertEquals(3, store.fingerprintCount(), "unchanged chunks are neither hashed nor compressed again");
        var replacement = new CompoundTag(); replacement.putInt("number", -1); rows.set(257, replacement);
        store.save(state); assertEquals(4, store.fingerprintCount());
        assertEquals(state, new ShardedNbtStore(directory.resolve("state.nbt")).load());
    }

    @Test void repeatedUpdatesRetainOnlyCurrentAndPreviousKnownChunks() throws Exception {
        Path path = directory.resolve("state.nbt"); var store = new ShardedNbtStore(path, true);
        var state = new CompoundTag(); var rows = new ListTag();
        for (int i = 0; i < 6000; i++) { var row = new CompoundTag(); row.putInt("value", i); rows.add(row); }
        state.put("rewards", rows); store.save(state);
        Path shards = directory.resolve("state-shards");
        Path unknown = shards.resolve("operator-note.txt"); Files.writeString(unknown, "keep");
        Path foreignHash = shards.resolve("a".repeat(64) + ".nbt"); Files.writeString(foreignHash, "not ours");
        for (int i = 1; i <= 80; i++) { var replacement = new CompoundTag(); replacement.putInt("value", -i); rows.set(0, replacement); store.save(state); }
        try (var files = Files.list(shards)) { assertEquals(27, files.count()); }
        assertEquals("keep", Files.readString(unknown)); assertEquals("not ours", Files.readString(foreignHash));
        assertEquals(state, new ShardedNbtStore(path).load());
        var previous = new AtomicNbtStore(directory.resolve("state.nbt.previous")).load();
        String hash = previous.getCompound("sections").getList("rewards", 8).getString(0);
        assertTrue(Files.isRegularFile(shards.resolve(hash + ".nbt")), "previous generation remains recoverable");
        assertEquals(-79, new AtomicNbtStore(shards.resolve(hash + ".nbt")).load().getList("entries", 10).getCompound(0).getInt("value"));
    }

    @Test void failedShardWriteKeepsPreviouslyPublishedManifest() throws Exception {
        Path path = directory.resolve("state.nbt"); var state = new CompoundTag();
        var rows = new ListTag(); var row = new CompoundTag(); row.putInt("value", 1); rows.add(row); state.put("rewards", rows);
        new ShardedNbtStore(path).save(state);
        Files.move(directory.resolve("state-shards"), directory.resolve("held"));
        Files.writeString(directory.resolve("state-shards"), "not a directory");
        var changed = state.copy(); changed.getList("rewards", 10).getCompound(0).putInt("value", 2);
        assertThrows(java.io.IOException.class, () -> new ShardedNbtStore(path).save(changed));
        Files.delete(directory.resolve("state-shards")); Files.move(directory.resolve("held"), directory.resolve("state-shards"));
        assertEquals(state, new ShardedNbtStore(path).load());
    }

    @Test void failedManifestPublishPreservesPreviousReadableState() throws Exception {
        Path path = directory.resolve("state.nbt"); var state = new CompoundTag();
        var rows = new ListTag(); var row = new CompoundTag(); row.putInt("value", 1); rows.add(row); state.put("outbox", rows);
        new ShardedNbtStore(path).save(state);
        Path blocker = directory.resolve("state.nbt.tmp"); Files.createDirectory(blocker);
        var changed = state.copy(); changed.getList("outbox", 10).getCompound(0).putInt("value", 2);
        assertThrows(java.io.IOException.class, () -> new ShardedNbtStore(path).save(changed));
        Files.delete(blocker);
        assertEquals(state, new ShardedNbtStore(path).load());
    }

    @Test void missingShardFailsClosedInsteadOfLosingRecords() throws Exception {
        Path path = directory.resolve("state.nbt"); var state = new CompoundTag();
        var rows = new ListTag(); var row = new CompoundTag(); row.putString("value", "durable"); rows.add(row);
        state.put("outbox", rows); new ShardedNbtStore(path).save(state);
        try (var files = Files.list(directory.resolve("state-shards"))) {
            Files.delete(files.filter(p -> p.toString().endsWith(".nbt")).findFirst().orElseThrow());
        }
        assertThrows(java.io.IOException.class, () -> new ShardedNbtStore(path).load());
    }
}
