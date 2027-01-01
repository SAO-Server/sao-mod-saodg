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
        SaodgNetwork.effectReceiver(cn.saodg.client.combat.CombatEffectsClient::receive);
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(SaodgRegistries.BLOOD_PORTAL.get(), net.minecraft.client.renderer.RenderType.translucent());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(SaodgRegistries.EXIT_PORTAL.get(), net.minecraft.client.renderer.RenderType.translucent());
    }); }
    @SubscribeEvent public static void shaders(net.minecraftforge.client.event.RegisterShadersEvent event) {
        shader(event, "combat_zone", com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR, cn.saodg.client.combat.CombatEffectsRenderer::shader);
        shader(event, "combat_light", com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP, LightBrush::shader);
        shader(event, "combat_glow", com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION, GlowPass::shader);
    }
    /** A shader the driver rejects must not stop the game from starting: its effects have a simpler look without it. */
    private static void shader(net.minecraftforge.client.event.RegisterShadersEvent event, String name, com.mojang.blaze3d.vertex.VertexFormat format, java.util.function.Consumer<net.minecraft.client.renderer.ShaderInstance> use) {
        use.accept(null);
        try { event.registerShader(new net.minecraft.client.renderer.ShaderInstance(event.getResourceProvider(), new net.minecraft.resources.ResourceLocation(Saodg.MOD_ID, name), format), use); }
        catch (java.io.IOException | RuntimeException error) { com.mojang.logging.LogUtils.getLogger().warn("Shader {} could not be loaded, its effects are drawn more simply", name, error); }
    }
    @SubscribeEvent public static void models(net.minecraftforge.client.event.ModelEvent.ModifyBakingResult event) { PortalModel.install(event); }
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(MENU); }
    @SubscribeEvent public static void overlays(RegisterGuiOverlaysEvent event) { event.registerAboveAll("dungeon", DungeonOverlay::render); }
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(SaodgRegistries.ARCHER.get(), net.minecraft.client.renderer.entity.SkeletonRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.BRUTE.get(), net.minecraft.client.renderer.entity.RavagerRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.END_GOLEM.get(), context -> new ScaledZombieRenderer(context, 3.1F, 1.2F));
        event.registerEntityRenderer(SaodgRegistries.WARDEN.get(), context -> new ScaledZombieRenderer(context, 1, .5F));
        event.registerEntityRenderer(SaodgRegistries.ENEMY.get(), context -> new ScaledZombieRenderer(context, 1, .5F));
        event.registerEntityRenderer(SaodgRegistries.DUELIST.get(), context -> new ScaledZombieRenderer(context, 1, .5F));
        event.registerEntityRenderer(SaodgRegistries.CHANNELER.get(), context -> new ScaledZombieRenderer(context, 1, .5F));
        event.registerEntityRenderer(SaodgRegistries.MARKER.get(), DungeonMarkerRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.DUNGEON_KEY.get(), DungeonKeyRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.REWARD_CHEST_ENTITY.get(), DungeonRewardChestRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.MATH_NPC.get(), net.minecraft.client.renderer.entity.VillagerRenderer::new);
        event.registerEntityRenderer(SaodgRegistries.SENTINEL.get(), context -> new ScaledZombieRenderer(context, 1.25F, .75F));
    }
    private ClientRegistration() {}
}
