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
        if (System.getProperty("saodg.uiPreviewTheme") != null) { destination = Path.of(destination).resolve(System.getProperty("saodg.uiPreviewTheme")).toString(); }
        var client = Minecraft.getInstance();
        if (System.getProperty("saodg.uiPreviewTheme") != null) { ClientOptions.THEME.set(System.getProperty("saodg.uiPreviewTheme")); }
        if (ticks == 0) {
            if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) { return; }
            client.options.fullscreen().set(false); if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 800); client.options.guiScale().set(2); client.resizeDisplay();
            var root = new CompoundTag(); root.putBoolean("permitted", true); root.putString("revision", "a".repeat(64));
            var entries = new ListTag(); AdminConfigCatalog.entries().forEach(entry -> entries.add(entry.view(true))); root.put("entries", entries);
            client.setScreen(new AdminConfigScreen(root, client.screen)); if (Boolean.getBoolean("saodg.eventsConfigPreview")) { press(client, "saodg.config.group.events"); }
            ticks = 1; return;
        }
        ticks++;
        if (Boolean.getBoolean("saodg.eventsConfigPreview")) {
            if (ticks == 41) { for (int i = 0; i < 6; i++) { client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1); } }
            if (ticks == 71) { client.getWindow().setWindowed(640, 480); client.resizeDisplay(); }
            String eventName = ticks == 40 ? "events" : ticks == 70 ? "events-more" : ticks == 100 ? "events-small" : "";
            if (!eventName.isEmpty()) {
                try {
                    var file = Path.of(destination).resolve("admin-config-" + eventName + ".png"); Files.createDirectories(file.getParent());
                    try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(file); }
                } catch (Exception error) { Saodg.LOGGER.error("Event config preview", error); }
                if (ticks == 100) { client.stop(); }
            }
            return;
        }
        if (ticks == 41) { press(client, "saodg.config.group.rewards"); }
        if (ticks == 42) { for (int i = 0; i < 3; i++) { client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1); } }
        if (ticks == 43) { edit(client, "rewards.mathBonusXp", "45"); }
        if (ticks == 71) { press(client, "saodg.config.group.performance"); }
        if (ticks == 72) { edit(client, "presentation.uiSyncIntervalTicks", "NaN"); }
        if (ticks == 101) {
            client.getWindow().setWindowed(640, 480); client.resizeDisplay();
            client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1);
            client.screen.mouseScrolled(client.screen.width / 2.0, client.screen.height / 2.0, -1);
        }
        if (ticks == 131) { client.getWindow().setWindowed(1280, 800); client.resizeDisplay(); showMenu(client, "lobby"); }
        if (ticks == 161) { showMenu(client, "map"); }
        if (ticks == 191) { showMenu(client, "results"); }
        if (ticks == 221) {
            var data = new CompoundTag(); data.putBoolean("permitted", true); data.putString("revision", "a".repeat(64));
            var entries = new ListTag(); AdminConfigCatalog.entries().forEach(entry -> entries.add(entry.view(true))); data.put("entries", entries);
            client.setScreen(new AdminConfigScreen(data, client.screen)); press(client, "saodg.config.group.difficulty");
        }
        if (ticks == 251) { client.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(accepted -> {}, Component.translatable("saodg.ui.death_risk_title"), Component.translatable("saodg.ui.death_risk_warning"))); }
        if (ticks == 281) { client.setScreen(new HudSettingsScreen(client.screen)); }
        if (ticks == 311) { client.getWindow().setWindowed(640, 480); client.resizeDisplay(); }
        String name = switch (ticks) { case 40 -> "runtime"; case 70 -> "rewards"; case 100 -> "performance"; case 130 -> "small"; case 160 -> "lobby-risk"; case 190 -> "exploration"; case 220 -> "report"; case 250 -> "difficulty"; case 280 -> "confirm-loss"; case 310 -> "display"; case 340 -> "display-small"; default -> ""; };
        if (name.isEmpty()) { return; }
        try {
            if (client.screen instanceof AdminConfigScreen) { UiPreviewAssertions.painter(cn.saodg.client.view.ScreenUi.Surface.ADMIN); }
            if (client.screen instanceof DungeonScreen) { UiPreviewAssertions.painter(cn.saodg.client.view.ScreenUi.Surface.DUNGEON); }
            if (client.screen instanceof HudSettingsScreen) { UiPreviewAssertions.painter(cn.saodg.client.view.ScreenUi.Surface.DISPLAY); }
            Path path = Path.of(destination).resolve("admin-config-" + name + ".png"); Files.createDirectories(path.getParent());
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(path); }
        } catch (Exception error) { Saodg.LOGGER.error("Admin config preview failed", error); }
        finally { if (ticks == 340) { client.stop(); } }
    }
    private static void showMenu(Minecraft client, String section) {
        var root = new CompoundTag(); root.putBoolean("development_enabled", true);
        var guide = new CompoundTag(); guide.putInt("server_maximum_players", 4); var difficulties = new ListTag();
        for (String id : cn.saodg.platform.forge.SaodgConfig.DIFFICULTIES) {
            var entry = new CompoundTag(); entry.putString("id", id); entry.putBoolean("unlocked", true);
            entry.putInt("required_floor", cn.saodg.platform.forge.SaodgConfig.DIFFICULTIES.indexOf(id) * 5 + 5); difficulties.add(entry);
        }
        guide.put("difficulties", difficulties); root.put("guide", guide);
        if (section.equals("lobby")) {
            var lobby = new CompoundTag(); lobby.putUUID("id", java.util.UUID.randomUUID()); lobby.putBoolean("owner", true);
            lobby.putBoolean("content_current", true); lobby.putBoolean("death_risk", true); lobby.putBoolean("progression_ready", true);
            lobby.putString("difficulty", "trial"); var members = new ListTag();
            for (String name : java.util.List.of("Kirito", "Asuna")) { var member = new CompoundTag(); member.putString("name", name); member.putUUID("id", java.util.UUID.randomUUID()); member.putBoolean("online", true); members.add(member); }
            lobby.put("members", members); root.put("lobby", lobby); root.putLong("lobby_remaining", 2200);
        } else {
            var id = java.util.UUID.randomUUID(); var run = new CompoundTag(); run.putUUID("id", id); run.putString("phase", "EXPLORING");
            var objective = new CompoundTag(); objective.putInt("id", 1); objective.putString("kind", "COMBAT"); objective.putString("objective", "saodg.objective.starred"); objective.putInt("remaining", 3); run.put("room_objective", objective);
            var rooms = new ListTag();
            for (int i = 0; i < 6; i++) { var room = new CompoundTag(); room.putInt("id", i); room.putString("kind", i == 0 ? "ENTRANCE" : "COMBAT"); room.putBoolean("completed", i < 2); var cells = new ListTag(); var cell = new CompoundTag(); cell.putInt("x", i % 3); cell.putInt("z", i / 3); cells.add(cell); room.put("cells", cells); rooms.add(room); }
            run.put("rooms", rooms); run.putInt("current_room", 1); run.putLong("elapsed", 2200); root.put("run", run);
            if (section.equals("results")) {
                run.putString("phase", "SETTLING"); var result = new CompoundTag(); result.putUUID("id", id); result.putString("difficulty", "extreme"); result.putInt("score", 280); result.putString("grade", "S+"); result.putLong("elapsed", 24000); result.putString("reward_status", "DISABLED");
                var results = new ListTag(); results.add(result); root.put("results", results); root.putBoolean("focus_current_run", true);
            }
        }
        ClientState.clear(); ClientState.accept(new cn.saodg.platform.forge.network.StateUpdate(java.util.UUID.randomUUID(), -1, 1, true, true, root, java.util.List.of()));
    }
    private static void press(Minecraft client, String key) {
        var message = Component.translatable(key).getString();
        client.screen.children().stream().filter(child -> child instanceof AbstractButton button && button.active && button.getMessage().getString().equals(message))
                .map(child -> (AbstractButton) child).findFirst().orElseThrow().onPress();
    }
    private static void edit(Minecraft client, String key, String value) {
        String label = Component.translatable("saodg.config.setting." + key).getString();
        var screen = (AdminConfigScreen) client.screen;
        for (int attempt = 0; attempt <= screen.uiModel().schema().rows("entries").size(); attempt++) {
            var field = screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.EditBox box && box.getMessage().getString().equals(label))
                    .map(child -> (net.minecraft.client.gui.components.EditBox) child).findFirst();
            if (field.isPresent()) { field.get().setValue(value); return; }
            var model = screen.uiModel();
            var rows = model.schema().rows("entries").stream().filter(entry -> entry.text("group").equals(model.group())).toList();
            int target = java.util.stream.IntStream.range(0, rows.size()).filter(i -> rows.get(i).text("key").equals(key)).findFirst().orElseThrow();
            screen.mouseScrolled(screen.width / 2.0, screen.height / 2.0, target < model.scroll() ? 1 : -1);
        }
        throw new AssertionError("Preview field unavailable after scrolling: " + key);
    }
    private AdminConfigPreview() {}
}
