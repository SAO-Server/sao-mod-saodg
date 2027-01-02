package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoHookStatus;
import cn.saodg.integration.sao.SaoEventsBinary;
import cn.saodg.integration.sao.StoryFloorAccess;
import cn.saodg.integration.sao.PatchedHealingGuard;
import cn.saodg.integration.sao.PatchedDamageGuard;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The local-slot hook is intentionally restricted to the exact read-only r234 reference. */
public final class SaoMixinPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> HASHES = Map.ofEntries(
            Map.entry("local.sao.gameplay.WeaponAccess", "00592ad7fdcb2396add188db54bd5b77f92e304d4847571a7fb0e10d9b76b815"),
            Map.entry("local.sao.points.PointsOrb", "9f7db222f7e3e9d663847a7f2c0018991c4d1df84d23a41ddfbf27241683c0a6"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.SocialSystem", "4d5dd9b2536adf405a385496da846a6c9cd187e62e890870f852f034d952783c"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.PetSystem", "83c8cb2dc213d4e0530bcb4d35eb43cd6e9dc010c0cd582c407912658df9b057"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.SaoMount", "d412117ec79e474d15f04824d08cebf16f13a7c3847a718f303720b5f7701f8f"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.SpiritPets", "80be1b8dff7a30805cf92502ad97af45e93af8e3628813e7054d6d3e8956420a"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.PetSkills", "4ac8afbd5cc46eb55615baa51cb314c90b3e245af2c1f40db5a91ec2aab3d20f"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.Professions", "0991a7b87634761badb02869c4f8d458ab21795a208f70345c2e4f4c98c0456c"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.ProfessionExpansion", "155c7a458ca3c071fb4b2204194e333fbe3d3f6c0a74a9a09b7768ebf7de3f67"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.BreathArts", "cd8f7dcc50faf98cd851b9cc3ad10f5b04faddc59c975c652b7d2fb974a37788"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.BreathMoves", "d449c3f6a074800882c3a0151f7591520bfe110f61abd4887c39b0f616aa0300"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.Professions$FireShot", "1347bbda20201c57c47f1ee2303736b53a9fe4380e78a43437446d77d302e101"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.Combat", "4368400624d3fab0125464d4fb1a059d384d1f471b2cdb8da00548e28120cbd1"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.BladeArts", "79081c0db14ea00dc9bfb3b27af15fce9d18d02b969b21a446789cd65840e4c9"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.BlueRoseArts", "ccd48ec12d38a273cb4722dacfb73881f8ba81303bb3b3c3207d20c0c7a62a19"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.VoidArts", "d4ef2f8214d92ac4abb85775648141c5a23a18f57159aaafa9aa44b961901a71"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.ElementalArts", "ae80272be01e87bb43fc2dd27f61c0468bd55b0a58bab2f731f2c892cef7bd85"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.WeaponPresentation", "39f7d7ff417baa11c57d0a7aea21e224b5d47fc2922e557f2ad3d4c78b570290"),
            Map.entry(SaoEventsBinary.CLASS_NAME, SaoEventsBinary.LEGACY_SHA256),
            Map.entry("cn.blockforge.generated.mod1cab0b39.KubeJsCompat", "d2e2e9feb7ddf7afadf162c515d67292d7e86bbb31447c2959cce7871c4a4f72"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.IceBowArts", "e20e1f388696ec21280a3a93ec07b50520a9f9a131441540efc531d24cf391e9"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.IceBowArts$Cast", "9a0be64ce58ef7f9a40e730d3e433872c9c46504cb971dbf34c5a13887f8972e"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.IceBowArts$Trail", "63fa22dfb637219b2bfe344050543aa152a2bc201b21248490f460255592d907"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.SaoNetwork", "e69db1a1e158a3443a947400b51012bd7f88d6c9a4c79da2304d31fa06130af1"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.ProfessionExpansion$Totem", "c6a175e7fa13f2e2cf3ffaeb56a64fb4f775c43666f22af9850eecad8fab163a"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.EpicACGWeaponSkills", "756e2fedcccc3727322153e3fd9f0b2b44de57dda1800634c0fe70d9d4705191"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.ExternalKillXp", "7a224762f30f6f398f75e3bef0a226ce5eac0504bfd7b061047bb7c7627c8b90"),
            Map.entry("cn.blockforge.generated.mod1cab0b39.MoonlightCrystalDrops", "cebc0fba735c981e420fd3b081a8e150906e03bc17c34a08910f7159a7eafbd8"));
    // Exact growth builds. The original r234 binaries remain valid for existing packs.
    static boolean growthBinary(String name, String hash) {
        return switch (name) {
            case "cn.blockforge.generated.mod1cab0b39.PetSystem" ->
                    "c8835da99245734c92ac36cd22d905eb30fc063db95297dcb9550b28d1cbc547".equals(hash)
                    || "5beb645e4b23baae1513230e1aacafa03ecfdd5a750800e2b284f9c3b8cf7113".equals(hash);
            case "cn.blockforge.generated.mod1cab0b39.PetSkills" ->
                    "4f97e8cc3bfd3302b97c8b800b23953d91a932b00225ade3a4bddb1f4b01266f".equals(hash)
                    || "58453f71a0b98c77267c04b8a67ae28068394a2b82241f0375c94c7b524b5747".equals(hash);
            default -> false;
        };
    }

    @Override public void onLoad(String mixinPackage) { HASHES.keySet().forEach(target -> SaoHookStatus.binary(target, "PENDING_BINARY_MATCH")); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".SaoProfessionHealingMixin") && patchedHealingOwner()) { return false; }
        if (mixinClassName.endsWith(".SaoCombatDamageMixin") && matchesOwner(PatchedDamageGuard.SWORD_PATCH, PatchedDamageGuard.SWORD_HASH)) { return false; }
        if (mixinClassName.endsWith(".SaoProfessionDamageMixin") && matchesOwner(PatchedDamageGuard.PROFESSION_PATCH, PatchedDamageGuard.PROFESSION_HASH)) { return false; }
        String hash = HASHES.get(targetClassName); if (hash == null) { return false; }
        try (var input = getClass().getClassLoader().getResourceAsStream(targetClassName.replace('.', '/') + ".class")) {
            if (input == null) { SaoHookStatus.binary(targetClassName, "TARGET_UNAVAILABLE"); return false; }
            byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            boolean supported = SaoEventsBinary.CLASS_NAME.equals(targetClassName) ? SaoEventsBinary.supported(digest) :
                    StoryFloorAccess.TARGET.equals(targetClassName) ? StoryFloorAccess.supportedOwner(digest) : hash.equals(digest) || growthBinary(targetClassName, digest);
            if (bytes.length > 2 * 1024 * 1024 || !supported) {
                SaoHookStatus.binary(targetClassName, "UNSUPPORTED_BINARY"); return false;
            }
            SaoHookStatus.binary(targetClassName, "BINARY_MATCH_HOOKS_UNOBSERVED"); return true;
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger("SAODG-SAO").warn("SAODG SAO mixin binary lookup failed for {}", targetClassName, error);
            SaoHookStatus.binary(targetClassName, "BINARY_LOOKUP_FAILED"); return false;
        }
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {
        if (mixin.endsWith(".SaoCombatMixin") && matchesOwner(PatchedDamageGuard.SWORD_PATCH, PatchedDamageGuard.SWORD_HASH)) { applyDamage(target, true); }
        if (mixin.endsWith(".SaoProfessionsMixin") && matchesOwner(PatchedDamageGuard.PROFESSION_PATCH, PatchedDamageGuard.PROFESSION_HASH)) { applyDamage(target, false); }
        if (mixin.endsWith(".SaoProfessionExpansionMixin") && patchedHealingOwner()) {
            boolean applied = PatchedHealingGuard.apply(target);
            SaoHookStatus.binary(PatchedHealingGuard.STATUS, applied ? "GUARDS_APPLIED_UNVERIFIED" : "GUARD_TARGETS_MISSING");
            if (!applied) { throw new IllegalStateException("Pinned balance owner healing targets changed; guards cannot be installed"); }
        }
    }
    private boolean patchedHealingOwner() {
        return matchesOwner(PatchedHealingGuard.PATCH, PatchedHealingGuard.HASH);
    }
    private void applyDamage(ClassNode target, boolean sword) {
        boolean applied = PatchedDamageGuard.apply(target, sword);
        SaoHookStatus.binary(sword ? "sao_gameplay_fixes:CombatDamage" : "sao_gameplay_fixes:ProfessionDamage", applied ? "GUARDS_APPLIED_UNVERIFIED" : "GUARD_TARGETS_MISSING");
        if (!applied) { throw new IllegalStateException("Pinned balance owner damage targets changed; guards cannot be installed"); }
    }
    private boolean matchesOwner(String owner, String hash) {
        try (var input = getClass().getClassLoader().getResourceAsStream(owner.replace('.', '/') + ".class")) {
            if (input == null) { return false; }
            byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
            return bytes.length <= 2 * 1024 * 1024 && hash.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger("SAODG-SAO").debug("SAODG SAO owner binary match failed for {}", owner, error);
            return false;
        }
    }
}
