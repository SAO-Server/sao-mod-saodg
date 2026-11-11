package cn.saodg.integration.sao;

import java.util.Set;

/** Audited binary variants sharing the native r234 XP contract; unknown writers stay disabled. */
final class SaoExperienceCompatibility {
    private static final Set<String> PLAYER_DATA = Set.of(
            "eb92019282348809f4867ca4f832efd44c259cd4bab952bce0fd5a8039ff5cb1",
            "714d12e48c4c8c6bc4b83692297e1da3b8e35f0b49b8bb31210eb3ac3d4c14f3");
    private static final String EXTERNAL_KILL_XP = "7a224762f30f6f398f75e3bef0a226ce5eac0504bfd7b061047bb7c7627c8b90";

    static boolean supportsBase(String playerData, String externalKillXp) {
        return playerData != null && PLAYER_DATA.contains(playerData) && EXTERNAL_KILL_XP.equals(externalKillXp);
    }

    private SaoExperienceCompatibility() {}
}
