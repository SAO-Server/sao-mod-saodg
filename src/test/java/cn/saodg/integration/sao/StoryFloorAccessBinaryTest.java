package cn.saodg.integration.sao;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class StoryFloorAccessBinaryTest {
    @Test void installedAccessOwnerMatchesPinnedInjectionBoundary() throws Exception {
        String path = System.getenv("SAODG_GAMEPLAY_REFERENCE_JAR");
        assumeTrue(path != null, "Set SAODG_GAMEPLAY_REFERENCE_JAR for the optional native boundary check");
        for (String reference : path.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
            assertTrue(Files.isRegularFile(Path.of(reference)), "Missing supplied reference: " + reference);
            try (var jar = new JarFile(reference);
                 var input = jar.getInputStream(jar.getJarEntry("local/sao/gameplay/WeaponAccess.class"))) {
                byte[] bytes = input.readAllBytes();
                assertTrue(StoryFloorAccess.supportedOwner(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))), "Reference owner was not verified");
                var node = new ClassNode(); new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG);
                assertEquals(1, node.methods.stream().filter(method -> method.name.equals("unlocked")
                        && method.desc.equals("(Lnet/minecraft/world/entity/player/Player;)I")).count());
            }
        }
    }
}
