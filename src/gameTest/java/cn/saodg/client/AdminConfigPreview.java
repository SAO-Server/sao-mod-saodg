package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.AdminConfigCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.nio.file.*;

/** Visual fixture only: default-value schema, no server connection, no persistence requests. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class AdminConfigPreview {
    private static int ticks;
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        String destination = System.getProperty("saodg.adminConfigPreview");
        if (destination == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        if (ticks == 0) {
            if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) { return; }
            client.options.fullscreen().set(false); if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 800); client.options.guiScale().set(2); client.resizeDisplay();
            var root = new CompoundTag(); root.putBoolean("permitted", true); root.putString("revision", "a".repeat(64));
            var entries = new ListTag(); AdminConfigCatalog.entries().forEach(entry -> entries.add(entry.view(true))); root.put("entries", entries);
            client.setScreen(new AdminConfigScreen(root, client.screen)); ticks = 1; return;
        }
        ticks++;
        if (ticks == 41) { press(client, "saodg.config.group.rewards"); }
        if (ticks == 42) { client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1); }
        if (ticks == 43) { edit(client, "rewards.mathBonusXp", "45"); }
        if (ticks == 71) { press(client, "saodg.config.group.performance"); }
        if (ticks == 72) { edit(client, "presentation.uiSyncIntervalTicks", "NaN"); }
        if (ticks == 101) {
            client.getWindow().setWindowed(640, 480); client.resizeDisplay();
            client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1);
            client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1);
        }
        String name = switch (ticks) { case 40 -> "runtime"; case 70 -> "rewards"; case 100 -> "performance"; case 130 -> "small"; default -> ""; };
        if (name.isEmpty()) { return; }
        try {
            Path path = Path.of(destination).resolve("admin-config-" + name + ".png"); Files.createDirectories(path.getParent());
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(path); }
        } catch (Exception error) { Saodg.LOGGER.error("Admin config preview failed", error); }
        finally { if (ticks == 130) { client.stop(); } }
    }
    private static void press(Minecraft client, String key) {
        var message = Component.translatable(key).getString();
        client.screen.children().stream().filter(child -> child instanceof AbstractButton button && button.active && button.getMessage().getString().equals(message))
                .map(child -> (AbstractButton) child).findFirst().orElseThrow().onPress();
    }
    private static void edit(Minecraft client, String key, String value) {
        String label = Component.translatable("saodg.config.setting." + key).getString();
        client.screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.EditBox field && field.getMessage().getString().equals(label))
                .map(child -> (net.minecraft.client.gui.components.EditBox) child).findFirst().orElseThrow().setValue(value);
    }
    private AdminConfigPreview() {}
}
