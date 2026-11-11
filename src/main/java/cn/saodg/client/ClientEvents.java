package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class ClientEvents {
    @SubscribeEvent public static void commands(net.minecraftforge.client.event.RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("saodg")
                .then(net.minecraft.commands.Commands.literal("display").executes(context -> openDisplay()))
                .then(net.minecraft.commands.Commands.literal("config")
                        .then(net.minecraft.commands.Commands.literal("display").executes(context -> openDisplay()))));
    }
    private static int openDisplay() {
        var minecraft = Minecraft.getInstance();
        minecraft.tell(() -> minecraft.setScreen(new HudSettingsScreen(null)));
        return 1;
    }
    private static boolean joined;
    private static ResourceKey<Level> dimension;
    @SubscribeEvent public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientState.clear(); AdminConfigClient.clear(); DungeonNotifications.clear(); joined = false; dimension = null;
    }
    @SubscribeEvent public static void respawned(ClientPlayerNetworkEvent.Clone event) {
        // Clear before later packets can enqueue the arrival/return notice, rather than at tick end.
        DungeonNotifications.clear();
    }
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void chat(net.minecraftforge.client.event.ClientChatReceivedEvent event) {
        if (DungeonNotifications.forwardingScopedChat()) { return; }
        boolean overlay = event instanceof net.minecraftforge.client.event.ClientChatReceivedEvent.System system && system.isOverlay();
        cn.saodg.client.view.UiMessages.receive(event.getMessage(), overlay, net.minecraft.Util.getMillis());
        if (DungeonNotifications.receive(event.getMessage(), overlay)) { event.setCanceled(true); return; }
        // A puzzle instruction goes to the card in the HUD column; chat keeps one line of it.
        var line = DungeonNotifications.puzzle(event.getMessage(), overlay);
        if (line != null) { event.setMessage(line); }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) { return; }
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.getConnection() == null) { return; }
        if (!joined) { joined = true; dimension = minecraft.player.level().dimension(); ClientState.requestFull(); }
        if (!minecraft.player.level().dimension().equals(dimension)) {
            dimension = minecraft.player.level().dimension(); ClientState.data().remove("run"); ClientState.requestFull();
        }
        while (ClientRegistration.MENU.consumeClick()) { minecraft.setScreen(new DungeonScreen()); }
    }
    private ClientEvents() {}
}
