package cn.saodg.client;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Opt-in only: opens an isolated copied test world, places a real arena, photographs it and exits. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class RewardChestScenePreview {
    private static volatile int stage;
    private static int ticks;
    private static int waiting;
    private static StructurePlacer placer;
    private static InstanceService.RuntimeRun run;

    @SubscribeEvent public static void client(TickEvent.ClientTickEvent event) {
        String output = System.getProperty("saodg.rewardChestScenePreview");
        if (output == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        if (stage < 0) { client.stop(); return; }
        if (stage == 0 && client.screen instanceof TitleScreen && client.getOverlay() == null) {
            stage = 1; client.options.hideGui = true; client.options.guiScale().set(2); client.options.gamma().set(1D);
            client.options.pauseOnLostFocus = false;
            client.options.fullscreen().set(false); if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 720);
            client.createWorldOpenFlows().loadLevel(client.screen, System.getProperty("saodg.rewardChestSceneWorld", "completion-rewards-preview"));
        }
        if (stage == 1 && ++waiting == 300) {
            try {
                var directory = Path.of(output); Files.createDirectories(directory);
                try (var screenshot = Screenshot.takeScreenshot(client.getMainRenderTarget())) { screenshot.writeToFile(directory.resolve("startup-diagnostic.png")); }
                cn.saodg.bootstrap.Saodg.LOGGER.info("Reward chest preview awaiting world: screen={}", client.screen == null ? "none" : client.screen.getClass().getName());
            } catch (Exception error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Scene startup diagnostic failed", error); }
        }
        if (stage == 1 && waiting > 1200) { client.stop(); return; }
        // This opt-in fixture opens a disposable world copy; custom dimensions require the experimental prompt.
        if (stage == 1 && client.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen
                && client.screen.getTitle().getString().contains("Experimental Settings")) {
            client.screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.AbstractButton button
                    && button.getMessage().getString().equals("Proceed"))
                    .findFirst().ifPresent(child -> ((net.minecraft.client.gui.components.AbstractButton) child).onPress());
        }
        if (stage != 3 || client.level == null || client.player == null) { return; }
        if (++ticks != 100 && ticks != 180 && ticks != 200) { return; }
        try {
            var directory = Path.of(output); Files.createDirectories(directory);
            try (var screenshot = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
                screenshot.writeToFile(directory.resolve(ticks == 100 ? "reward-chest-center.png" : ticks == 180 ? "reward-chest-closeup.png" : "reward-chest-open.png"));
            }
            if (ticks == 100) { client.getSingleplayerServer().execute(() -> camera(client.getSingleplayerServer(), false)); }
            else if (ticks == 180) { client.getSingleplayerServer().execute(() -> {
                var chest = client.getSingleplayerServer().getLevel(InstanceServiceDimension.KEY).getEntity(run.rewardChestEntity);
                if (chest instanceof cn.saodg.platform.forge.entity.DungeonRewardChest box) { box.showOpen(); }
            }); }
            else { client.stop(); }
        } catch (Exception error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Reward chest scene preview failed", error); client.stop(); }
    }

    @SubscribeEvent public static void server(TickEvent.ServerTickEvent event) {
        if (System.getProperty("saodg.rewardChestScenePreview") == null || event.phase != TickEvent.Phase.END || stage < 1 || stage > 2) { return; }
        var server = event.getServer(); if (server.getPlayerList().getPlayerCount() == 0) { return; }
        try {
            var instances = InstanceService.require(server); var level = server.getLevel(InstanceServiceDimension.KEY);
            if (stage == 1) {
                var snapshot = instances.content(); var boss = snapshot.rooms().get("saodg:boss/01_gilded_crown");
                var blood = snapshot.rooms().get("saodg:fixed/rune_blood_hall");
                var entry = new Layout.PlacedRoom(0, blood.id(), Layout.Kind.OUTPOST, new Cell(0, 0), 0, blood.shape(), blood.template().ports());
                var arena = new Layout.PlacedRoom(1, boss.id(), Layout.Kind.BOSS, Layout.BOSS_ARENA_ORIGIN, 0, boss.shape(), boss.template().ports());
                var layout = new Layout(17, snapshot.hash(), List.of(entry, arena), List.of(new Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
                var record = new RunRecord(UUID.randomUUID(), 1, List.of(server.getPlayerList().getPlayers().get(0).getUUID()),
                        layout, snapshot, snapshot.dungeons().get("saodg:ruins_01"), "trial");
                record.phase = RunPhase.SETTLING; run = new InstanceService.RuntimeRun(record, layout, snapshot);
                placer = new StructurePlacer(level, record.id, StructurePlacer.prepare(level, record.slot, layout, snapshot)); stage = 2;
            }
            if (!placer.tick(16384)) { return; }
            run.rewardChest = cn.saodg.platform.forge.RewardChestScene.place(instances, run, level, List.of(cn.saodg.platform.forge.block.RewardChestTier.values()));
            // Keep the furnishing chunks ticking while the spectator camera is transferred from the overworld.
            // Temporary no-save entities would otherwise disappear if the placement tickets unload first.
            camera(server, true); stage = 3;
        } catch (Exception error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Reward chest scene setup failed", error); stage = -1; }
    }

    private static void camera(net.minecraft.server.MinecraftServer server, boolean wide) {
        try {
            var player = server.getPlayerList().getPlayers().get(0); player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            var arena = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow();
            var at = cn.saodg.platform.forge.RewardChestScene.center(run, arena);
            cn.saodg.bootstrap.Saodg.LOGGER.info("Reward scene boxes: {}", run.rewardChests.keySet().stream()
                    .map(id -> server.getLevel(InstanceServiceDimension.KEY).getEntity(id)).map(entity -> entity == null ? "missing" : entity.position().toString()).toList());
            var method = InstanceService.class.getDeclaredMethod("controlledTeleport", net.minecraft.server.level.ServerPlayer.class,
                    net.minecraft.server.level.ServerLevel.class, double.class, double.class, double.class, float.class, float.class);
            method.setAccessible(true);
            method.invoke(InstanceService.require(server), player, server.getLevel(InstanceServiceDimension.KEY), at.getX() + (wide ? 10.5 : 7.5),
                    at.getY() + (wide ? 12D : 6.5D), at.getZ() + (wide ? 14.5 : 10.5), 144F, wide ? 35F : 27F);
        } catch (Exception error) { throw new IllegalStateException(error); }
    }
    private RewardChestScenePreview() {}
}
