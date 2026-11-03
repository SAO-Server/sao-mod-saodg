package cn.saodg;

import cn.saodg.platform.forge.SaodgConfig;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Isolated fixtures have no SAO/FTB pack. Production still defaults to requiring its floor ledger. */
@Mod.EventBusSubscriber(modid = "saodg")
public final class StandaloneGameTestEnvironment {
    @SubscribeEvent public static void started(ServerStartedEvent event) {
        if (event.getServer() instanceof net.minecraft.gametest.framework.GameTestServer) {
            SaodgConfig.REQUIRE_SAO_FLOORS.set(false);
            SaodgConfig.BACKGROUND_PREGENERATION.set(false);
        }
    }
    private StandaloneGameTestEnvironment() {}
}
