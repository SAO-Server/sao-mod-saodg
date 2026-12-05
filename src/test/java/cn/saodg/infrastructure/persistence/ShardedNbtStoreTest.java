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
