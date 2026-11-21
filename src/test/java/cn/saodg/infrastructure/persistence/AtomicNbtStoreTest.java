package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AtomicNbtStoreTest {
    @TempDir Path directory;

    @Test
    void compressedLimitProtectsThePreviousJournalBeforeReplacement() throws IOException {
        Path path = directory.resolve("state.nbt");
        var previous = new CompoundTag();
        previous.putString("state", "confirmed");
        new AtomicNbtStore(path).save(previous);
        byte[] original = Files.readAllBytes(path);
        var store = new AtomicNbtStore(path, original.length);
        assertEquals(previous, store.load());
        store.save(previous);

        var oversized = new CompoundTag();
        byte[] payload = new byte[1024];
        new Random(71).nextBytes(payload);
        oversized.putByteArray("payload", payload);
        assertEquals("journal exceeds size limit", assertThrows(IOException.class, () -> store.save(oversized)).getMessage());
        assertArrayEquals(original, Files.readAllBytes(path));
        assertEquals(previous, new AtomicNbtStore(path).load());
    }
}
