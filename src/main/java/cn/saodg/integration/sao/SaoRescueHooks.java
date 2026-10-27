package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Observes the native success branch; it never calls tryDown, heals, or awards native coins. */
public final class SaoRescueHooks {
    private static final Map<MinecraftServer, String> OBSERVED = new WeakHashMap<>();
    public static String health(MinecraftServer server) { return OBSERVED.getOrDefault(server, SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SocialSystem")); }
    public static ServerPlayer filter(ServerPlayer candidate, ServerPlayer rescued) {
        if (candidate == null) { return null; }
        OBSERVED.put(rescued.server, "FILTER_OBSERVED_UNVERIFIED");
        return SaodgApi.canSupport(candidate, rescued) ? candidate : null;
    }
    public static void success(ServerPlayer rescued, CompoundTag nativeData) {
        try {
            if (!rescued.server.isSameThread()) { return; }
            UUID rescuer = UUID.fromString(nativeData.getString("rescuer"));
            ServerPlayer helper = rescued.server.getPlayerList().getPlayer(rescuer);
            var service = InstanceService.find(rescued.server);
            OBSERVED.put(rescued.server, "SUCCESS_BRANCH_OBSERVED_UNVERIFIED");
            if (helper != null && service != null) { service.encounters().candidateRescue(helper, rescued); }
        } catch (RuntimeException error) {
            if (!"HOOK_ERROR".equals(OBSERVED.put(rescued.server, "HOOK_ERROR"))) { Saodg.LOGGER.warn("SAODG native rescue proof unavailable", error); }
        }
    }
    private SaoRescueHooks() {}
}
