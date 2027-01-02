package cn.saodg.integration.sao;

import cn.saodg.platform.forge.AssetGuard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public final class SaoPetAssetHooks {
    private static final Set<MinecraftServer> OBSERVED = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));
    public static boolean frozen(ServerPlayer player) {
        if (!player.server.isSameThread()) { return true; }
        OBSERVED.add(player.server); return AssetGuard.frozen(player);
    }
    public static String health(MinecraftServer server) {
        return OBSERVED.contains(server) ? "GUARD_OBSERVED_UNVERIFIED" : SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.PetSystem");
    }
    public static void stopped(MinecraftServer server) { OBSERVED.remove(server); }
    private SaoPetAssetHooks() {}
}
