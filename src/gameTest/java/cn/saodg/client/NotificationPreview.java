package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.network.DungeonNotice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import java.nio.file.*;
import java.util.UUID;

/** Opt-in isolated client: exercise actual notification delivery with a cancelling chat subscriber. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class NotificationPreview {
    private static int ticks;
    private static boolean started, cancelled;
    private static final UUID CONTEXT = UUID.randomUUID();

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void cancelChat(net.minecraftforge.client.event.ClientChatReceivedEvent event) {
        if (System.getProperty("saodg.notificationPreview") != null && event.getMessage().getContents() instanceof TranslatableContents text
                && (text.getKey().startsWith("saodg.event.") || text.getKey().equals("saodg.secret.room_complete"))) {
            cancelled = true; event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) throws Exception {
        String output = System.getProperty("saodg.notificationPreview");
        if (output == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        if (!started && client.screen instanceof TitleScreen && client.getOverlay() == null) {
            started = true; client.options.pauseOnLostFocus = false; client.options.guiScale().set(2);
            client.options.fullscreen().set(false); if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 800);
            client.createWorldOpenFlows().loadLevel(client.screen, "notification-preview"); return;
        }
        if (started && client.player == null && client.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen) {
            client.screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.AbstractButton button && button.getMessage().getString().equals("Proceed"))
                    .findFirst().ifPresent(child -> ((net.minecraft.client.gui.components.AbstractButton) child).onPress());
        }
        if (client.player == null || client.level == null) { return; }
        ++ticks;
        if (ticks == 20 || ticks == 40) {
            client.setScreen(null); client.options.hideGui = false; ClientOptions.HUD.set(true);
            ClientState.data().putUUID("notification_context", CONTEXT);
            DungeonNotifications.clear(); cancelled = false;
            var message = ticks == 20 ? Component.translatable("saodg.event.pending", 3, Component.translatable("saodg.event.name.whisper"), Component.translatable("saodg.event.required"))
                    : Component.translatable("saodg.secret.room_complete", 3, 1);
            DungeonNotifications.receiveScoped(new DungeonNotice(CONTEXT, message));
            var field = DungeonNotifications.class.getDeclaredField("QUEUE"); field.setAccessible(true);
            var queue = (cn.saodg.client.notice.TransientNoticeQueue<?>) field.get(null);
            if (!cancelled || queue.active(net.minecraft.Util.getMillis()) == null || queue.pendingCount() != 0 || DungeonNotifications.forwardingScopedChat()) {
                throw new IllegalStateException("Scoped notice lost to chat cancellation, duplicated, or forwarding flag leaked");
            }
            Saodg.LOGGER.info("SAODG popup verified despite chat cancellation: {}", message.getString());
        }
        if (ticks == 22 || ticks == 42) {
            if (DungeonNotifications.frame(client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight(), 220) == null) {
                throw new IllegalStateException("Scoped notice vanished before rendering");
            }
            Path directory = Path.of(output); Files.createDirectories(directory);
            try (var picture = Screenshot.takeScreenshot(client.getMainRenderTarget())) { picture.writeToFile(directory.resolve(ticks == 22 ? "event-popup.png" : "secret-popup.png")); }
        }
        if (ticks == 46) { client.stop(); }
    }
}
