package cn.saodg.bootstrap;

import cn.saodg.platform.forge.SaodgCommands;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.application.CompatibilityService;
import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(Saodg.MOD_ID)
public final class Saodg {
    public static final String MOD_ID = "saodg";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Saodg() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, SaodgConfig.SPEC);
        SaodgNetwork.register();
        MinecraftForge.EVENT_BUS.addListener(SaodgCommands::register);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarting);
    }

    private void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("SAODG baseline: protocol={}, preset={}, detectedMods={}, admission={}",
                SaodgNetwork.PROTOCOL_VERSION, SaodgConfig.PRESET.get(),
                CompatibilityService.detectedMods(), CompatibilityService.admissionBlockers());
    }
}
