package cn.saodg.integration.sao;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SaoEventsBinaryTest {
    @Test void onlyAuditedVariantsAreAccepted() {
        assertTrue(SaoEventsBinary.supported(SaoEventsBinary.LEGACY_SHA256));
        assertTrue(SaoEventsBinary.supported("fface51f512479922f659c10c3b692e8e379c9dbf986d001da8a94749995a704"));
        assertFalse(SaoEventsBinary.supported(null));
        assertFalse(SaoEventsBinary.supported("0".repeat(64)));
    }

    @Test void installedNeoforgePortPreservesEveryMethodExceptSmithRightClick() throws Exception {
        String legacy = System.getenv("SAODG_LEGACY_SAO_JAR");
        String port = System.getenv("SAODG_NATIVE_MOB_JAR");
        assumeTrue(legacy != null && port != null, "Set both SAO jar paths for the real binary audit");
        byte[] before = read(legacy), after = read(port);
        assertEquals(SaoEventsBinary.LEGACY_SHA256, digest(before));
        assertEquals("fface51f512479922f659c10c3b692e8e379c9dbf986d001da8a94749995a704", digest(after));
        var original = parse(before); var migrated = parse(after);
        var click = migrated.methods.stream().filter(m -> m.name.equals("rightClick")).findFirst().orElseThrow();
        assertEquals("(Lnet/minecraftforge/event/entity/player/PlayerInteractEvent$RightClickItem;)V", click.desc);
        assertEquals(1, click.instructions.size());
        assertEquals(org.objectweb.asm.Opcodes.RETURN, click.instructions.getFirst().getOpcode());
        // Re-emit with a fresh constant pool: raw byte offsets and pool indices are not semantics.
        assertArrayEquals(withoutRightClick(original), withoutRightClick(migrated),
                "Death XP/loot, ice hits, status reads, player ticks and all other methods must remain identical");
    }

    private static byte[] read(String path) throws Exception {
        try (var jar = new JarFile(Path.of(path).toFile());
             var input = jar.getInputStream(jar.getJarEntry(SaoEventsBinary.CLASS_NAME.replace('.', '/') + ".class"))) {
            return input.readAllBytes();
        }
    }
    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static ClassNode parse(byte[] bytes) {
        var node = new ClassNode(); new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG); return node;
    }
    private static byte[] withoutRightClick(ClassNode node) {
        node.methods.removeIf(m -> m.name.equals("rightClick"));
        var writer = new ClassWriter(0); node.accept(writer); return writer.toByteArray();
    }
}

