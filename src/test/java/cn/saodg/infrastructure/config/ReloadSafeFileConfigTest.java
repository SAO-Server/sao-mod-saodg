package cn.saodg.infrastructure.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.ConfigFormat;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.ConfigParser;
import com.electronwill.nightconfig.core.io.ConfigWriter;
import com.electronwill.nightconfig.core.io.ParsingMode;
import com.electronwill.nightconfig.toml.TomlFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class ReloadSafeFileConfigTest {
    private static final String CONTENT = "[dungeon]\nmaxPlayers = 4\n[difficulty]\nrequireSaoFloors = true\n";
    @TempDir Path directory;

    @Test void unprotectedAutosaveReproducesDuplicateTableDuringReload() throws Exception {
        race(false);
    }

    @Test void guardedWritesWaitForReloadThenPersistWithoutCorruptingOtherTables() throws Exception {
        race(true);
    }

    @Test void wrappingIsIdempotentAndLeavesNonFileConfigsUntouched() throws Exception {
        var memory = CommentedConfig.inMemory();
        assertSame(memory, ReloadSafeFileConfig.wrap(memory));
        Path path = directory.resolve("normal.toml"); Files.writeString(path, CONTENT);
        try (var file = CommentedFileConfig.builder(path).sync().autosave().build()) {
            file.load();
            var guarded = (CommentedFileConfig) ReloadSafeFileConfig.wrap(file);
            assertSame(guarded, ReloadSafeFileConfig.wrap(guarded));
            assertEquals(path, guarded.getNioPath());
            guarded.set("dungeon.maxPlayers", 3); guarded.save(); guarded.load();
            assertEquals(3, guarded.getInt("dungeon.maxPlayers"));
        }
    }

    private void race(boolean protectedWrites) throws Exception {
        Path path = directory.resolve("race-" + protectedWrites + ".toml"); Files.writeString(path, CONTENT);
        var format = new GatedFormat();
        try (var file = CommentedFileConfig.builder(path, format).sync().autosave().concurrent().build()) {
            file.load();
            CommentedConfig writes = protectedWrites ? ReloadSafeFileConfig.wrap(file) : file;
            var reloadError = new AtomicReference<Throwable>(); var writeError = new AtomicReference<Throwable>();
            var loader = new Thread(() -> {
                try { file.load(); } catch (Throwable error) { reloadError.set(error); }
            }, "test-config-reload");
            var setter = new Thread(() -> {
                try { writes.set("difficulty.requireSaoFloors", false); } catch (Throwable error) { writeError.set(error); }
            }, "test-config-set");
            format.armed.set(true);
            try {
                loader.start();
                assertTrue(format.paused.await(5, TimeUnit.SECONDS), "Reload must actually pause before reading the difficulty table");
                setter.start();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (setter.getState() != Thread.State.BLOCKED && setter.isAlive() && System.nanoTime() < deadline) {
                    java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
                }
                assertEquals(Thread.State.BLOCKED, setter.getState(), "Setter must meet the real NightConfig load/save monitor");
                assertEquals(!protectedWrites, file.contains("difficulty.requireSaoFloors"),
                        "An unprotected setter mutates before blocking in save; a guarded setter must not mutate during parsing");
            } finally {
                format.resume.countDown(); loader.join(5000); setter.join(5000);
            }
            assertFalse(loader.isAlive()); assertFalse(setter.isAlive()); assertNull(writeError.get());
            if (protectedWrites) {
                assertNull(reloadError.get(), "The real parser must finish before settings mutate");
                try (var readback = CommentedFileConfig.of(path)) {
                    readback.load();
                    assertFalse((Boolean) readback.get("difficulty.requireSaoFloors"));
                    assertEquals(4, readback.getInt("dungeon.maxPlayers"));
                }
            } else {
                assertNotNull(reloadError.get(), "The baseline race must reproduce, not merely pass under an easy schedule");
                assertTrue(reloadError.get().getMessage().contains("has been declared twice"), reloadError.get().toString());
            }
        }
    }

    /** Real TomlParser and WriteSyncFileConfig; only the reader's scheduling is controlled. */
    private static final class GatedFormat implements ConfigFormat<CommentedConfig> {
        final AtomicBoolean armed = new AtomicBoolean();
        final CountDownLatch paused = new CountDownLatch(1), resume = new CountDownLatch(1);
        @Override public ConfigWriter createWriter() { return TomlFormat.instance().createWriter(); }
        @Override public CommentedConfig createConfig(Supplier<Map<String, Object>> maps) { return TomlFormat.instance().createConfig(maps); }
        @Override public boolean supportsComments() { return true; }
        @Override public ConfigParser<CommentedConfig> createParser() {
            var delegate = TomlFormat.instance().createParser();
            return new ConfigParser<>() {
                @Override public ConfigFormat<CommentedConfig> getFormat() { return GatedFormat.this; }
                @Override public CommentedConfig parse(Reader reader) { return delegate.parse(reader); }
                @Override public void parse(Reader reader, Config target, ParsingMode mode) {
                    if (!armed.getAndSet(false)) { delegate.parse(reader, target, mode); return; }
                    delegate.parse(new FilterReader(reader) {
                        int offset;
                        @Override public int read() throws IOException {
                            if (offset == CONTENT.indexOf("[difficulty]")) {
                                paused.countDown();
                                try {
                                    if (!resume.await(5, TimeUnit.SECONDS)) { throw new IOException("reload scheduling timed out"); }
                                } catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IOException(error); }
                            }
                            int value = super.read(); offset++; return value;
                        }
                        @Override public int read(char[] chars, int start, int length) throws IOException {
                            if (length == 0) { return 0; }
                            int value = read(); if (value == -1) { return -1; }
                            chars[start] = (char) value; return 1;
                        }
                    }, target, mode);
                }
            };
        }
    }
}
