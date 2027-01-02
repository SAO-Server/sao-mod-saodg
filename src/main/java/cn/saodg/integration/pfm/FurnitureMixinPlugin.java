package cn.saodg.integration.pfm;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Optional client-only adapter for the inspected PFM 1.5.0 atlas discovery implementation. */
public final class FurnitureMixinPlugin implements IMixinConfigPlugin {
    private static final String SOURCE = "com/unlikepaladin/pfm/mixin/PFMAtlasLoaderMixin.class";
    private static final String HASH = "2515d85a1aee7de5483ed88a65a22fc85d12ba7076b8276e0b4e158221443b36";

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        try (var input = getClass().getClassLoader().getResourceAsStream(SOURCE)) {
            if (input == null) { return false; }
            byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
            return bytes.length <= 2 * 1024 * 1024 && HASH.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (Exception unavailable) {
            org.slf4j.LoggerFactory.getLogger("SAODG-PFM").debug("SAODG PFM binary check failed for {}", SOURCE, unavailable);
            return false;
        }
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {
        if (!PaletteSupplierGuard.apply(target)) {
            throw new IllegalStateException("Pinned PFM palette discovery method missing; compatibility guard cannot be applied");
        }
        org.slf4j.LoggerFactory.getLogger("SAODG-PFM").info("SAODG PFM palette supplier guard applied to {}", name);
    }
}
