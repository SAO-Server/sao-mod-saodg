package cn.saodg.bootstrap;

import cn.saodg.platform.forge.SaodgCommands;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.application.CompatibilityService;
import cn.saodg.application.InstanceApiBridge;
import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.content.ContentCatalog;
import cn.saodg.platform.forge.InstanceEvents;
import cn.saodg.platform.forge.SaodgRegistries;
import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

@Mod(Saodg.MOD_ID)
public final class Saodg {
    public static final String MOD_ID = "saodg";
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final ContentCatalog CONTENT = new ContentCatalog();

    public Saodg() {
        InstanceApiBridge.install();
        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                () -> () -> cn.saodg.client.ClientRegistration.registerConfiguration());
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, SaodgConfig.SPEC);
        FMLJavaModLoadingContext.get().getModEventBus().addListener((net.minecraftforge.fml.event.config.ModConfigEvent event) -> {
            if (event.getConfig().getSpec() == SaodgConfig.SPEC
                    && (event instanceof net.minecraftforge.fml.event.config.ModConfigEvent.Loading
                    || event instanceof net.minecraftforge.fml.event.config.ModConfigEvent.Reloading)) {
                SaodgConfig.SPEC.setConfig(cn.saodg.infrastructure.config.ReloadSafeFileConfig.wrap(event.getConfig().getConfigData()));
            }
        });
        SaodgNetwork.register();
        SaodgRegistries.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.saodg.platform.forge.DungeonSounds.register(FMLJavaModLoadingContext.get().getModEventBus());
        MinecraftForge.EVENT_BUS.register(InstanceEvents.class);
        MinecraftForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(CONTENT));
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END && InstanceService.find(event.getServer()) != null) {
                var runtime = InstanceService.find(event.getServer()); var phase = runtime.timingPhase(); long started = System.nanoTime();
                try { runtime.tick(); }
                finally { runtime.recordTiming(phase, System.nanoTime() - started); }
            }
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> {
            var runtime = InstanceService.find(event.getServer());
            if (runtime != null) { runtime.stop(); }
            cn.saodg.integration.kubejs.BridgeRegistry.remove(event.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener(SaodgCommands::register);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarting);
    }

    private void onServerStarting(ServerStartingEvent event) {
        try { InstanceService.start(event.getServer(), CONTENT); }
        catch (Exception error) { LOGGER.error("SAODG runtime unavailable; journal preserved and admission closed", error); }
        LOGGER.info("SAODG baseline: protocol={}, preset={}, detectedMods={}, admission={}",
                SaodgNetwork.PROTOCOL_VERSION, SaodgConfig.PRESET.get(),
                CompatibilityService.detectedMods(), CompatibilityService.admissionBlockers());
    }
}
