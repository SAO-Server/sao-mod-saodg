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
    private static int recoveryPhase, recoveredAt, delayedAt;
    private static long remainingBeforeCancel;
    private static cn.saodg.platform.forge.network.ClientAction delayed;
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) throws Exception {
        String output = System.getProperty("saodg.partyReadyPreview");
        if (output == null || event.phase != TickEvent.Phase.END) { return; }
        if (System.getProperty("saodg.uiPreviewTheme") != null) { output = Path.of(output).resolve(System.getProperty("saodg.uiPreviewTheme")).toString(); }
        var client = Minecraft.getInstance();
        if (System.getProperty("saodg.uiPreviewTheme") != null) { ClientOptions.THEME.set(System.getProperty("saodg.uiPreviewTheme")); }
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
            boolean recovery = Boolean.getBoolean("saodg.refreshRecoveryPreview");
            boolean idle = Boolean.getBoolean("saodg.lobbyActivityPreview");
            if (!recovery && readyAt >= 0 && ticks == readyAt + (idle ? 40 : 4)) {
                remainingBeforeCancel = ClientState.data().getLong("lobby_remaining");
                capture(output, "ready.png"); cancel.onPress();
            }
            if (recovery && readyAt >= 0) {
                if (recoveryPhase == 0 && ticks >= readyAt + 4) {
                    // Fault injection only: allocate a request in the real client tracker, but drop its outbound packet.
                    var sequence = ClientState.class.getDeclaredField("sequence"); sequence.setAccessible(true);
                    long request = sequence.getLong(null) + 1; sequence.setLong(null, request);
                    var field = ClientState.class.getDeclaredField("PENDING"); field.setAccessible(true);
                    if (!((PendingUiAction) field.get(null)).begin(request, "UNREADY", net.minecraft.Util.getMillis() - 10001)) { throw new AssertionError("Could not inject a missing request"); }
                    var lobby = ClientState.data().getCompound("lobby");
                    delayed = new cn.saodg.platform.forge.network.ClientAction(cn.saodg.platform.forge.network.ClientAction.Kind.UNREADY, lobby.getUUID("id"), lobby.getLong("revision"), request, "");
                    recoveryPhase = 1;
                } else if (recoveryPhase == 1 && ticks >= readyAt + 8) {
                    if (!ClientState.timedOut() || cancel == null || cancel.active) { throw new AssertionError("Missing request must time out and disable mutation buttons"); }
                    capture(output, "timeout.png"); find(client, "saodg.ui.refresh").onPress(); recoveryPhase = 2;
                } else if (recoveryPhase == 2 && !ClientState.waiting() && cancel != null && cancel.active) {
                    recoveredAt = ticks; recoveryPhase = 3;
                } else if (recoveryPhase == 3 && ticks >= recoveredAt + 4) {
                    if (!ClientState.data().getCompound("lobby").getBoolean("all_ready")) { throw new AssertionError("Refresh retried the missing mutation"); }
                    capture(output, "recovered.png"); cn.saodg.platform.forge.SaodgNetwork.request(delayed); delayedAt = ticks; recoveryPhase = 4;
                } else if (recoveryPhase == 4 && ticks >= delayedAt + 10) {
                    if (!ClientState.data().getCompound("lobby").getBoolean("all_ready")) { throw new AssertionError("Late old mutation bypassed the refresh fence"); }
                    cancel.onPress(); recoveryPhase = 5;
                }
            }
            if (readyAt >= 0 && cancel == null && canceledAt < 0 && (find(client, "saodg.ui.ready") != null || find(client, "saodg.ui.confirm_loss_ready") != null)) { canceledAt = ticks; }
            if (canceledAt >= 0 && ticks == canceledAt + 4) {
                if (ClientState.data().getCompound("lobby").getBoolean("all_ready")) { throw new AssertionError("Cancellation did not reach the server"); }
                if (idle && ClientState.data().getLong("lobby_remaining") <= remainingBeforeCancel + 10) { throw new AssertionError("Actual cancellation did not renew idle time"); }
                capture(output, "canceled.png"); Saodg.LOGGER.info("SAODG readiness preview: real cancel request acknowledged and departure blocked"); client.stop();
                if (idle) { Saodg.LOGGER.info("SAODG lobby inactivity preview: successful cancellation renewed countdown from {} to {} without restoring readiness", remainingBeforeCancel, ClientState.data().getLong("lobby_remaining")); }
                if (recovery) { Saodg.LOGGER.info("SAODG refresh recovery verified: timeout released by actual refresh, late packet rejected, new explicit cancellation succeeded"); }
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
        UiPreviewAssertions.painter(cn.saodg.client.view.ScreenUi.Surface.DUNGEON);
        UiPreviewAssertions.actions(Minecraft.getInstance().screen, "saodg.ui.unready", "saodg.ui.ready", "saodg.ui.confirm_loss_ready", "saodg.ui.start", "gui.done");
        Files.createDirectories(Path.of(directory));
        try (var picture = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) { picture.writeToFile(Path.of(directory).resolve(filename)); }
    }
}
