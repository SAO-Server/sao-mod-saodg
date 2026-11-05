package cn.saodg.client;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.nio.file.*;

/** Opt-in real integrated-server request and screenshots in the existing isolated preview world. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class PartyReadyPreview {
    private static boolean started, requested;
    private static int ticks, readyAt = -1, canceledAt = -1;
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) throws Exception {
        String output = System.getProperty("saodg.partyReadyPreview");
        if (output == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        if (!started && client.screen instanceof TitleScreen && client.getOverlay() == null) {
            started = true; client.options.pauseOnLostFocus = false; client.options.guiScale().set(2);
            client.options.fullscreen().set(false); if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 800);
            client.createWorldOpenFlows().loadLevel(client.screen, "notification-preview"); return;
        }
        if (started && client.player == null && client.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen) {
            client.screen.children().stream().filter(child -> child instanceof AbstractButton button && button.getMessage().getString().equals("Proceed"))
                    .findFirst().ifPresent(child -> ((AbstractButton) child).onPress());
        }
        if (client.player == null || client.level == null) { return; }
        ++ticks;
        if (!requested && ticks >= 20) {
            requested = true; var server = client.getSingleplayerServer(); var id = client.player.getUUID();
            server.execute(() -> {
                try {
                    var runtime = InstanceService.require(server); var player = server.getPlayerList().getPlayer(id);
                    var lobby = runtime.createLobby(player, "trial"); runtime.confirm(player, lobby.revision(), true); runtime.ui().openParty(player);
                } catch (Exception error) { throw new IllegalStateException("Readiness preview setup failed", error); }
            });
        }
        if (client.screen instanceof DungeonScreen) {
            var cancel = find(client, "saodg.ui.unready");
            if (cancel != null && cancel.active && readyAt < 0) { readyAt = ticks; }
            if (readyAt >= 0 && ticks == readyAt + 4) { capture(output, "ready.png"); cancel.onPress(); }
            if (readyAt >= 0 && cancel == null && canceledAt < 0 && (find(client, "saodg.ui.ready") != null || find(client, "saodg.ui.confirm_loss_ready") != null)) { canceledAt = ticks; }
            if (canceledAt >= 0 && ticks == canceledAt + 4) {
                if (ClientState.data().getCompound("lobby").getBoolean("all_ready")) { throw new AssertionError("Cancellation did not reach the server"); }
                capture(output, "canceled.png"); Saodg.LOGGER.info("SAODG readiness preview: real cancel request acknowledged and departure blocked"); client.stop();
            }
        }
        if (ticks > 400) { throw new AssertionError("Readiness preview timed out"); }
    }
    private static AbstractButton find(Minecraft client, String key) {
        String label = Component.translatable(key).getString();
        return client.screen.children().stream().filter(child -> child instanceof AbstractButton button && button.getMessage().getString().equals(label))
                .map(child -> (AbstractButton) child).findFirst().orElse(null);
    }
    private static void capture(String directory, String filename) throws Exception {
        Files.createDirectories(Path.of(directory));
        try (var picture = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) { picture.writeToFile(Path.of(directory).resolve(filename)); }
    }
}
