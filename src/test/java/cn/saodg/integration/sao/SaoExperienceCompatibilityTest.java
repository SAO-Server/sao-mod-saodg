package cn.saodg.integration.sao;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SaoExperienceCompatibilityTest {
    private static final String EXTERNAL = "7a224762f30f6f398f75e3bef0a226ce5eac0504bfd7b061047bb7c7627c8b90";

    @Test void acceptsOriginalAndOath08NativeOwners() {
        assertTrue(SaoExperienceCompatibility.supportsBase("eb92019282348809f4867ca4f832efd44c259cd4bab952bce0fd5a8039ff5cb1", EXTERNAL));
        assertTrue(SaoExperienceCompatibility.supportsBase("714d12e48c4c8c6bc4b83692297e1da3b8e35f0b49b8bb31210eb3ac3d4c14f3", EXTERNAL));
    }

    @Test void rejectsMissingAndChangedOwnersOrCaptureHooks() {
        assertFalse(SaoExperienceCompatibility.supportsBase(null, EXTERNAL));
        assertFalse(SaoExperienceCompatibility.supportsBase("unknown", EXTERNAL));
        assertFalse(SaoExperienceCompatibility.supportsBase("714d12e48c4c8c6bc4b83692297e1da3b8e35f0b49b8bb31210eb3ac3d4c14f3", "unknown"));
    }
}
