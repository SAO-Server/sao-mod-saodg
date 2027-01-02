package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Observes the native success branch; it never calls tryDown, heals, or awards native coins. */
public final class SaoRescueHooks {
    private static final Map<MinecraftServer, String> OBSERVED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, Map<UUID, Integer>> SUCCESSES = Collections.synchronizedMap(new WeakHashMap<>());
    private record FinalDeath(ServerPlayer player, DamageSource source, UUID run) {}
    private static final ThreadLocal<FinalDeath> FINAL_DEATH = new ThreadLocal<>();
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
            if (helper != null && service != null) {
                service.encounters().candidateRescue(helper, rescued);
                if (service.ownerOf(rescued) != null && SaodgApi.canSupport(helper, rescued)) {
                    var successes = SUCCESSES.computeIfAbsent(rescued.server, ignored -> new ConcurrentHashMap<>());
                    successes.values().removeIf(tick -> tick != rescued.server.getTickCount());
                    successes.put(rescued.getUUID(), rescued.server.getTickCount());
                }
            }
        } catch (RuntimeException error) {
            if (!"HOOK_ERROR".equals(OBSERVED.put(rescued.server, "HOOK_ERROR"))) { Saodg.LOGGER.warn("SAODG native rescue proof unavailable", error); }
        }
    }
    /** The pinned native method tests a stale countdown after its successful rescue branch. */
    public static int remaining(int remaining, ServerPlayer rescued, CompoundTag data) {
        if (remaining > 0 || !rescued.server.isSameThread()) { return remaining; }
        var successes = SUCCESSES.get(rescued.server);
        if (successes == null || successes.getOrDefault(rescued.getUUID(), -1) != rescued.server.getTickCount()
                || data.getInt("downed") != 0 || !rescued.isAlive() || rescued.getHealth() <= 1) { return remaining; }
        successes.remove(rescued.getUUID());
        OBSERVED.put(rescued.server, "FINAL_TICK_RESCUE_OBSERVED_UNVERIFIED");
        return 1;
    }
    /** Preserve the owner's damage call and source, identifying only this exact native timeout. */
    public static boolean timeoutHurt(ServerPlayer player, DamageSource source, float amount, CompoundTag data) {
        var service = InstanceService.find(player.server); UUID run = service == null ? null : service.ownerOf(player);
        if (!player.server.isSameThread() || run == null || !source.is(DamageTypes.GENERIC_KILL)
                || !data.getBoolean("downedFinal") || data.getInt("downed") != 0) { return player.hurt(source, amount); }
        var previous = FINAL_DEATH.get(); FINAL_DEATH.set(new FinalDeath(player, source, run));
        try {
            OBSERVED.put(player.server, "FINAL_DEATH_OBSERVED_UNVERIFIED");
            return player.hurt(source, amount);
        } finally { if (previous == null) { FINAL_DEATH.remove(); } else { FINAL_DEATH.set(previous); } }
    }
    public static boolean nativeFinalDeath(net.minecraft.world.entity.LivingEntity entity, DamageSource source) {
        var context = FINAL_DEATH.get();
        if (context == null || context.player() != entity || context.source() != source || !context.player().server.isSameThread()) { return false; }
        var service = InstanceService.find(context.player().server);
        return service != null && context.run().equals(service.ownerOf(entity));
    }
    public static void stopped(MinecraftServer server) { OBSERVED.remove(server); SUCCESSES.remove(server); FINAL_DEATH.remove(); }
    private SaoRescueHooks() {}
}
