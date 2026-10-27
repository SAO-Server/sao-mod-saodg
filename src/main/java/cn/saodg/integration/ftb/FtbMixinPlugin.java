package cn.saodg.integration.ftb;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** The legacy kill hook is optional and restricted to the inspected FTB Quests 2001.4.22 class. */
public final class FtbMixinPlugin implements IMixinConfigPlugin {
    private static final String TARGET = "dev.ftb.mods.ftbquests.quest.task.KillTask";
    private static final String HASH = "507957eb93a069c4cfb0ca0f5136009bae1e7df5e7ec1cab9a5023a00c57eab8";
    private static volatile String status = "UNOBSERVED";
    public static String health() { return status; }
    @Override public void onLoad(String mixinPackage) { status = "PENDING_BINARY_MATCH"; }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String name, String mixin) {
        if (!TARGET.equals(name)) { return false; }
        try (var input = getClass().getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (input == null) { status = "UNAVAILABLE"; return false; }
            byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
            boolean match = bytes.length <= 2 * 1024 * 1024 && HASH.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            status = match ? "BINARY_MATCH_UNVERIFIED" : "UNSUPPORTED_BINARY"; return match;
        } catch (Exception error) { status = "BINARY_LOOKUP_FAILED"; return false; }
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) { status = "HOOKS_APPLIED_UNVERIFIED"; }
}
