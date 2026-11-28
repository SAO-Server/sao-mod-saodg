package cn.saodg.integration.sao;

import java.util.Set;

/** Audited binary variants sharing the native r234 XP contract; unknown writers stay disabled. */
final class SaoExperienceCompatibility {
    private static final Set<String> PLAYER_DATA = Set.of(
            "eb92019282348809f4867ca4f832efd44c259cd4bab952bce0fd5a8039ff5cb1",
            "714d12e48c4c8c6bc4b83692297e1da3b8e35f0b49b8bb31210eb3ac3d4c14f3");
    private static final String EXTERNAL_KILL_XP = "7a224762f30f6f398f75e3bef0a226ce5eac0504bfd7b061047bb7c7627c8b90";
    private static final CurveClasses ORIGINAL_FIXES = new CurveClasses(
            "de0032e05bc44b9c53552524fb26b412bcd51c28f5a5f9ae20b418f3555d86d9",
            "1f21e351ad8591bb59d9852a991cf0e4c33164f77f83cd06ba1768bf5852e618",
            "5b9c24a078022ce5230368804f02b27328481581237eb248f0b5712f064992e8");
    private static final CurveClasses NEOFORGE_FIXES = new CurveClasses(
            "c8061db52a0892b11c8ab3f18b49bb391515eaa26833097d6f1eafdd015dd347",
            "ba0292efd5671a0c14fb4bd6f25638fd12eb3b080eb7d390932de8194b709eed",
            "c9dfe842d4bc50dc41f101ffc3ecf307f045e6ae163899f3a0feab3bdbb76c5a");
    // The optimized OATH 0.8.3 Combat build recompiles the same curve-v2 owner.
    private static final CurveClasses COMBAT_FIXES = new CurveClasses(
            "a2ec728d76cfbeb91ea8146fcbc4f01e3995a2b508451003a76666bc24f436b4",
            "9b688d0fe610ade5a795cc534f2cae7a6001ef41bf67f4836aa9eb973a89f6a5",
            "a9b174fd74da740d4ebf618e136f101735bc400b0f23446b5a62c437a83d291c");
    private static final String COMBAT_PROGRESSION_RULES = "434cec9490b6d27dcc97255b4fb8070712f55db5b0743baca61036225b8b9ccb";
    private static final String COMBAT_MIXIN_CONFIG = "da3f61a176abc70116b13ae4dbf56fafbbcf192300c1ddc2af1dd090ecca5f7c";

    record CurveClasses(String growthPolicy, String awardMixin, String migrationMixin) {
        boolean absent() {
            return growthPolicy.isEmpty() && awardMixin.isEmpty() && migrationMixin.isEmpty();
        }
    }

    static boolean supportsBase(String playerData, String externalKillXp) {
        return playerData != null && PLAYER_DATA.contains(playerData) && EXTERNAL_KILL_XP.equals(externalKillXp);
    }

    static boolean supportsStandaloneCurve(CurveClasses classes) {
        return ORIGINAL_FIXES.equals(classes) || NEOFORGE_FIXES.equals(classes);
    }

    static boolean supportsCombatCurve(CurveClasses classes, String rules, String mixinConfig, boolean registered) {
        return registered && COMBAT_FIXES.equals(classes) && COMBAT_PROGRESSION_RULES.equals(rules)
                && COMBAT_MIXIN_CONFIG.equals(mixinConfig);
    }

    private SaoExperienceCompatibility() {}
}
