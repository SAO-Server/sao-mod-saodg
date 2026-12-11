package cn.saodg.integration.sao;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Converts Core rescue events and native downed timeouts into dungeon candidates. */
public final class SaoRescueHooks {
    private static final Map<ServerPlayer, Integer> TIMEOUTS = Collections.synchronizedMap(new WeakHashMap<>());

    static void rescued(ServerPlayer rescuer, ServerPlayer downed) {
        if (rescuer == null || downed == null || !downed.server.isSameThread() || rescuer.server != downed.server) {
            return;
        }
        var service = InstanceService.find(downed.server);
        if (service != null) {
            service.encounters().candidateRescue(rescuer, downed);
        }
    }

    /** Core posts this on the server thread immediately before applying its lethal damage. */
    static void timedOut(ServerPlayer player) {
        if (!player.server.isSameThread()) { return; }
        var service = InstanceService.find(player.server);
        if (service != null && service.ownerOf(player) != null) {
            TIMEOUTS.put(player, player.server.getTickCount());
        }
    }

    public static boolean nativeFinalDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.server.isSameThread()
                || !event.getSource().is(DamageTypes.GENERIC_KILL) || event.getSource().getEntity() != null
                || event.getSource().getDirectEntity() != null) { return false; }
        Integer tick = TIMEOUTS.remove(player);
        return tick != null && tick == player.server.getTickCount();
    }

    private SaoRescueHooks() {}
}
