package cn.saodg.integration.sao;

import java.util.Set;

/** Audited r234 variants; the NeoForge port only removes the smith-hammer right-click handler. */
public final class SaoEventsBinary {
    public static final String CLASS_NAME = "cn.blockforge.generated.mod1cab0b39.SaoEvents";
    public static final String LEGACY_SHA256 = "6daf0eb184452b7520d54b1624c063cb06e14edcedc3223b88edc05d59164691";
    private static final Set<String> SUPPORTED = Set.of(LEGACY_SHA256,
            "fface51f512479922f659c10c3b692e8e379c9dbf986d001da8a94749995a704");

    private SaoEventsBinary() {}

    public static boolean supported(String sha256) { return sha256 != null && SUPPORTED.contains(sha256); }
}
