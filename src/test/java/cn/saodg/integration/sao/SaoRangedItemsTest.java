package cn.saodg.integration.sao;

import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SaoRangedItemsTest {
    private static final String ARCHER = "local.sao.archer.ArcherBow";
    private static final String RESOURCE = "local/sao/archer/ArcherBow.class";

    // Opt-in binary check: do not distribute the pack's proprietary JAR as a test fixture.
    private URL reference() throws Exception {
        String path = System.getenv("SAODG_ARCHER_REFERENCE_JAR");
        assumeTrue(path != null && Files.isRegularFile(Path.of(path)), "Set SAODG_ARCHER_REFERENCE_JAR to test the installed native addon");
        return Path.of(path).toUri().toURL();
    }

    @Test void installedArcherBowIsRecognizedWithoutInitializingTheOptionalMod() throws Exception {
        try (var loader = new URLClassLoader(new URL[] {reference()}, getClass().getClassLoader())) {
            var type = Class.forName(ARCHER, false, loader);
            assertSame(BowItem.class, type.getSuperclass());
            assertTrue(SaoRangedItems.supported(type), "Every registered tier uses this previously rejected class");
        }
    }

    @Test void changedNativeBinaryCannotReuseTheArcherClassName() throws Exception {
        try (var loader = new URLClassLoader(new URL[] {reference()}, getClass().getClassLoader()) {
            @Override public InputStream getResourceAsStream(String name) {
                InputStream input = super.getResourceAsStream(name);
                if (!RESOURCE.equals(name) || input == null) { return input; }
                try (input) {
                    byte[] bytes = input.readAllBytes(); bytes[bytes.length - 1] ^= 1;
                    return new ByteArrayInputStream(bytes);
                } catch (IOException error) { throw new IllegalStateException(error); }
            }
        }) {
            assertFalse(SaoRangedItems.supported(Class.forName(ARCHER, false, loader)));
        }
    }

    @Test void arbitraryBowSubclassAndOrdinaryItemRemainUnsupported() {
        assertFalse(SaoRangedItems.supported(UnlistedBow.class));
        assertFalse(SaoRangedItems.supported(Item.class));
    }

    private static final class UnlistedBow extends BowItem {
        UnlistedBow() { super(new Item.Properties()); }
    }
}
