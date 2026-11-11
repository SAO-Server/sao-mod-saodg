package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import cn.saodg.platform.forge.SaodgNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Forge only discovers this subscriber on the physical client. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientRegistration {
    public static final KeyMapping MENU = new KeyMapping("key.saodg.menu", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_UNKNOWN, "key.categories.saodg");
    public static void registerConfiguration() {
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.CLIENT, ClientOptions.SPEC);
        net.minecraftforge.fml.ModLoadingContext.get().registerExtensionPoint(net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> new HudSettingsScreen(parent)));
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) { event.enqueueWork(() -> {
        cn.saodg.client.ui.window.Windows.install(); DungeonHudCard.install();
        SaodgNetwork.clientReceiver(ClientState::accept);
        SaodgNetwork.noticeReceiver(DungeonNotifications::receiveScoped);
        SaodgNetwork.configReceiver(AdminConfigClient::accept);
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(SaodgRegistries.BLOOD_PORTAL.get(), net.minecraft.client.renderer.RenderType.translucent());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(SaodgRegistries.EXIT_PORTAL.get(), net.minecraft.client.renderer.RenderType.translucent());
    }); }
    @SubscribeEvent public static void markerLayer(net.minecraftforge.client.event.EntityRenderersEvent.RegisterLayerDefinitions event) { event.registerLayerDefinition(DungeonMarkerRenderer.LAYER, DungeonMarkerRenderer::layer); }
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(MENU); }
    @SubscribeEvent public static void overlays(RegisterGuiOverlaysEvent event) { event.registerAboveAll("dungeon", DungeonOverlay::render); }
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(SaodgRegistries.ARCHER.get(), net.minecraft.client.renderer.entity.SkeletonRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.BRUTE.get(), net.minecraft.client.renderer.entity.RavagerRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.END_GOLEM.get(), EndGolemRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.WARDEN.get(), RuinsEnemyRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.ENEMY.get(), RuinsEnemyRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.DUELIST.get(), RuinsEnemyRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.CHANNELER.get(), RuinsEnemyRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.MARKER.get(), DungeonMarkerRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.DUNGEON_KEY.get(), DungeonKeyRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.REWARD_CHEST_ENTITY.get(), DungeonRewardChestRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.MATH_NPC.get(), net.minecraft.client.renderer.entity.VillagerRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.SENTINEL.get(), SentinelRenderer::new);
    }
    private ClientRegistration() {}
}
