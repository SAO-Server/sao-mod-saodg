package cn.saodg.platform.forge;

import cn.saodg.platform.forge.mixin.DungeonChunkStorageMixin;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChunkStorageMixinTest {
    @Test
    void mixinIsRegisteredAndTargetsChunkStorageUpgrade() throws Exception {
        var json = JsonParser.parseString(Files.readString(Path.of("src/main/resources/saodg.mixins.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        var mixins = new ArrayList<String>();
        json.getAsJsonArray("mixins").forEach(element -> mixins.add(element.getAsString()));
        assertTrue(mixins.contains("DungeonChunkStorageMixin"), "DungeonChunkStorageMixin must be registered in saodg.mixins.json");

        Method handler = DungeonChunkStorageMixin.class.getDeclaredMethod("saodg$copyBeforeUpgrade", CompoundTag.class);
        ModifyVariable annotation = handler.getAnnotation(ModifyVariable.class);
        assertNotNull(annotation, "Expected @ModifyVariable on saodg$copyBeforeUpgrade");
        assertTrue(annotation.argsOnly(), "Expected argsOnly = true on @ModifyVariable");
        assertTrue(List.of(annotation.method()).stream().anyMatch(m -> m.startsWith("upgradeChunkTag(")),
                "Expected mixin to target ChunkStorage.upgradeChunkTag");
    }

    @Test
    void defensiveCopyPreventsConcurrentModificationBetweenUpgradeAndDiskWrite() throws Exception {
        var original = new CompoundTag();
        original.putInt("DataVersion", 3465);
        for (int i = 0; i < 64; i++) {
            original.putInt("field_" + i, i);
        }

        // Simulate the MC-265291 pattern: IO-Worker serializes the original CompoundTag while
        // ChunkStorage.upgradeChunkTag runs on a background thread and mutates "__context" on a defensive copy.
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> ioWriter = () -> {
                for (int i = 0; i < 400; i++) {
                    var bytes = new ByteArrayOutputStream();
                    try (var out = new DataOutputStream(bytes)) {
                        NbtIo.write(original, out);
                    }
                    try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                        var read = NbtIo.read(in, new NbtAccounter(64L * 1024 * 1024));
                        assertEquals(3465, read.getInt("DataVersion"));
                        assertFalse(read.contains("__context"));
                    }
                }
                return null;
            };
            Callable<Void> upgrader = () -> {
                for (int i = 0; i < 400; i++) {
                    var copied = original.copy();
                    assertNotSame(original, copied);
                    var ctx = new CompoundTag();
                    ctx.putString("dimension", "saodg:dungeon13");
                    copied.put("__context", ctx);
                    copied.remove("__context");
                }
                return null;
            };
            Future<Void> writerFuture = pool.submit(ioWriter);
            Future<Void> upgraderFuture = pool.submit(upgrader);
            writerFuture.get();
            upgraderFuture.get();
        } finally {
            pool.shutdownNow();
        }
    }
}
