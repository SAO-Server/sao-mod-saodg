package cn.saodg.integration.sao;

/** JDK-only status: the early mixin plugin must not resolve Minecraft classes. */
public final class SaoHookStatus {
    private static final java.util.Map<String, String> STATES = new java.util.concurrent.ConcurrentHashMap<>();
    public static String binary(String target) { return STATES.getOrDefault(target, "NOT_OBSERVED"); }
    public static void binary(String target, String status) { STATES.put(target, status); }
    private SaoHookStatus() {}
}
