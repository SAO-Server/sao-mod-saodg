package cn.saodg.integration.tacz;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Optional TACZ 1.1.8-hotfix hooks. Unsupported classes never gain projectile or weapon authority. */
public final class TaczMixinPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> HASHES = Map.ofEntries(
            Map.entry("com.tacz.guns.entity.EntityKineticBullet", "ea003f88189835df0e95aacbd75b5805d2f9ff8def48ddc15f98756f078ea016"),
            Map.entry("com.tacz.guns.item.ModernKineticGunScriptAPI", "79a8bee06638f7f33230bd9e26e9d4d3fa3acbf91ac678225cc179af85ec09da"),
            Map.entry("com.tacz.guns.item.ModernKineticGunItem", "396d1af17b8a945533a636ea109ead553dd24b3148084b9141ae333238aea99f"),
            Map.entry("com.tacz.guns.util.ExplodeUtil", "1a758218cef1fef3acb79edbfedf1a454fd976cc584d1401c8f572097ce87057"),
            Map.entry("com.tacz.guns.util.block.ProjectileExplosion", "d93401d788bd838622e29fe68f8d70134551752e24cbb9c4b4849bb94ced134b"),
            Map.entry("com.tacz.guns.entity.EntityKineticBullet$MaybeMultipartEntity", "01e4b02a11a956749346cf9743acac52f0e1e3fc73703c262ee9cb9cdd84f54f"),
            Map.entry("com.tacz.guns.entity.shooter.ShooterDataHolder", "b9b339d912159266c66a429815947a25138c63141f23887eb5ba5d02433c2065"),
            Map.entry("com.tacz.guns.api.util.LuaNbtAccessor", "e76ddd4c4dc7bd3d404364755b1934b07d84e2ec58d4767299e664f211113221"),
            Map.entry("com.tacz.guns.api.util.LuaEntityAccessor", "570ca98c5daa95034128410a72e5adffbcb05a5ca1ab12e5d9b8fa2115e85f98"),
            Map.entry("com.tacz.guns.entity.shooter.LivingEntityFireSelect", "e937510f35aa240dfd1f0bc163cdc4eeff9f1ae6d16efa3bb86569f1a2adad57"),
            Map.entry("com.tacz.guns.entity.shooter.LivingEntityShoot", "fe7488d58a381d83ff9746c192118a049e8fea2671945aa76cf5596a539940f2"));
    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();
    private static final Map<String, String> STATUS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> BINARY = new ConcurrentHashMap<>();
    public static boolean applied(String name) { return APPLIED.contains(name); }
    public static Map<String, String> health() { return Map.copyOf(STATUS); }
    public static boolean matches(String name) {
        String expected = HASHES.get(name); if (expected == null) { return false; }
        Boolean known = BINARY.get(name); if (known != null) { return known; }
        try (var input = TaczMixinPlugin.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (input == null) { STATUS.put(name, "UNAVAILABLE"); return false; }
            byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
            boolean match = bytes.length <= 2 * 1024 * 1024 && expected.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            STATUS.put(name, match ? applied(name) ? "HOOKS_APPLIED_UNVERIFIED" : "BINARY_MATCH_UNVERIFIED" : "UNSUPPORTED_BINARY"); BINARY.put(name, match); return match;
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger("SAODG-TACZ").warn("SAODG TACZ mixin binary lookup failed for {}", name, error);
            STATUS.put(name, "BINARY_LOOKUP_FAILED"); return false;
        }
    }
    @Override public void onLoad(String mixinPackage) { HASHES.keySet().forEach(TaczMixinPlugin::matches); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String name, String mixin) { return matches(name); }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) { APPLIED.add(name); STATUS.put(name, "HOOKS_APPLIED_UNVERIFIED"); }
}
