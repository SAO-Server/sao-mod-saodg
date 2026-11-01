package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.network.StateUpdate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Opt-in render fixture: public projected state only, no world or server connection. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class PuzzlePreview {
    private static final List<String> CASES = List.of("circuit_delta", "circuit_partial", "circuit_star", "circuit_accelerating", "circuit_gap", "circuit_done", "balance", "flow");
    private static int ticks, current;
    private static String waitingScreen = "";
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        String destination = System.getProperty("saodg.puzzlePreview");
        if (destination == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        if (ticks == 0) {
            String screen = client.screen == null ? "none" : client.screen.getClass().getSimpleName();
            if (!screen.equals(waitingScreen)) { waitingScreen = screen; Saodg.LOGGER.info("Puzzle preview waiting on screen {}", screen); }
            if (screen.equals("AccessibilityOnboardingScreen") && client.getOverlay() == null) { client.setScreen(new TitleScreen()); return; }
            if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) { return; }
            client.options.fullscreen().set(false);
            if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 720); client.options.guiScale().set(2); client.resizeDisplay();
            show(CASES.get(current)); ticks = 1; return;
        }
        if (++ticks % 30 != 0) { return; }
        try {
            Path path = Path.of(destination).resolve(CASES.get(current) + ".png"); Files.createDirectories(path.getParent());
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(path); }
            Saodg.LOGGER.info("Puzzle projected-state preview saved: {}", path);
            if (++current == CASES.size()) { client.stop(); } else { show(CASES.get(current)); }
        } catch (Exception error) { Saodg.LOGGER.error("Puzzle preview failed", error); client.stop(); }
    }
    private static void show(String name) {
        var root = new CompoundTag(); var run = new CompoundTag(); UUID id = UUID.randomUUID();
        run.putUUID("id", id); run.putString("phase", "EXPLORING"); run.putLong("revision", 1); run.putLong("elapsed", 3670);
        run.putLong("limit", 30000); root.put("run", run);
        var room = new CompoundTag(); room.putInt("id", 7); room.putString("kind", "PUZZLE"); room.putBoolean("can_act", true);
        room.putBoolean("hint_available", true); room.putBoolean("reset_available", true); room.putBoolean("exit_available", true);
        room.putInt("secrets_total", 1); room.putInt("secrets_found", 0); room.putLong("puzzle_revision", 3);
        String type = name.startsWith("circuit") ? "circuit" : name; room.putString("puzzle", type);
        boolean failed = false, completed = name.endsWith("star") || name.endsWith("accelerating") || name.endsWith("gap") || name.endsWith("done");
        room.putBoolean("puzzle_failed", failed); room.putBoolean("puzzle_completed", completed); room.putBoolean("failure_recorded", failed);
        room.putBoolean("reset_available", !failed && !completed);
        room.putString("objective", failed ? "saodg.objective.puzzle_failed" : completed ? "saodg.objective.completed" : "saodg.objective.puzzle");
        if (type.equals("circuit")) {
            boolean started = name.endsWith("accelerating") || name.endsWith("gap") || name.endsWith("done");
            int[] controls = name.endsWith("delta") ? new int[]{0, 0, 1} : name.endsWith("partial") ? new int[]{0, 0, 0}
                    : name.endsWith("accelerating") ? new int[]{1, 1, 0} : name.endsWith("gap") ? new int[]{1, 0, 0}
                    : name.endsWith("done") ? new int[]{1, 0, 1} : new int[]{0, 1, 0};
            room.putBoolean("completed", completed); room.putBoolean("motor_started", started); room.putBoolean("circuit_bonus_completed", name.endsWith("done"));
            room.putString("motor_status", "saodg.puzzle.motor_" + (name.endsWith("done") ? "bonus_done" : started ? name.substring(8) : completed ? "ready" : "prepare"));
            room.putLong("window", name.endsWith("accelerating") ? 80 : name.endsWith("gap") ? 8 : 0);
            room.putIntArray("controls", controls); room.putInt("progress", completed ? 3 : 0);
            room.putIntArray("targets", new int[]{1, 1, 1});
        } else if (type.equals("balance")) {
            room.putIntArray("controls", new int[]{2, 1, 0}); room.putIntArray("values", new int[]{7}); room.putIntArray("targets", new int[]{13}); room.putInt("progress", 1);
        } else {
            room.putIntArray("controls", new int[]{2, 0, 1}); room.putIntArray("values", new int[]{2, 3, 1}); room.putIntArray("targets", new int[]{1, 2, 3});
        }
        run.put("room_objective", room);
        ClientState.accept(StateUpdate.diff(UUID.randomUUID(), 0, true, true, new CompoundTag(), root));
    }
}
