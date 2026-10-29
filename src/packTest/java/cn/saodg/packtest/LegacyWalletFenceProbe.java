package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.integration.kubejs.BridgeRegistry;
import cn.saodg.platform.forge.SaodgConfig;
import com.google.gson.GsonBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Real Rhino owner query and retained-player-file checks, with all admission flags left closed. */
final class LegacyWalletFenceProbe {
    private int ticks;
    private boolean done;
    LegacyWalletFenceProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packLegacyWalletFenceAcceptance") || ++ticks < 40) { return; }
        done = true;
        var report = new LinkedHashMap<String, Object>(); NativeOwnerProbe.Actor actor = null;
        var log = LoggerFactory.getLogger("SAODG-Legacy-Wallet-Fence-Probe");
        try {
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            var server = event.getServer();
            require(server.getPlayerList().getPlayerCount() == 0 && InstanceService.require(server).runs().isEmpty(), "No real players or runs allowed");
            require(!SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get() && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get()
                    && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER, "Formal admission and rewards must remain closed");
            require(BridgeRegistry.wallet(server) != null && BridgeRegistry.wallet(server).id().equals("sao:pack_wallet_v1"), "Real wallet missing");
            report.put("bridge_health", BridgeRegistry.health(server));
            report.put("runtime", net.minecraftforge.fml.ModList.get().getModContainerById("saodg").orElseThrow().getModInfo().getVersion().toString());
            actor = NativeOwnerProbe.prepareActor(server, "dg_fence_probe"); var player = actor.player();
            report.put("actor", player.getUUID().toString());
            server.getPlayerList().placeNewPlayer(actor.connection(), player);
            var bridge = BridgeRegistry.bind(server); var files = PlayerSaveBarrier.nativeFiles(server);
            var forge = player.getPersistentData();
            var kube = (CompoundTag) player.getClass().getMethod("kjs$getPersistentData").invoke(player);
            var originalForge = forge.copy(); var originalKube = kube.copy();
            files.save(player); var baseline = files.read(player.getUUID());
            require(baseline != null && baseline.hasUUID("UUID") && baseline.getUUID("UUID").equals(player.getUUID()), "Actual baseline save missing");
            try {
                report.put("stage", "clean_actual_owner");
                require(bridge.legacyWalletOnlyScope(player), "Clean real actor must prove wallet-only scope");
                BridgeRegistry.externalAssets(player).run();
                report.put("real_rhino_clear", true);

                report.put("stage", "live_forge_history");
                receipt(forge);
                require(!bridge.legacyWalletOnlyScope(player), "Forge history must reject wallet-only scope");
                blocked(() -> BridgeRegistry.externalAssets(player));
                restore(forge, originalForge);

                report.put("stage", "live_kube_history");
                receipt(kube);
                require(!bridge.legacyWalletOnlyScope(player), "Kube history must reject wallet-only scope");
                blocked(() -> BridgeRegistry.externalAssets(player));
                files.save(player); restore(kube, originalKube);

                report.put("stage", "disk_only_history");
                require(!bridge.legacyWalletOnlyScope(player), "Real retained disk history cannot be hidden by memory cleanup");
                blocked(() -> BridgeRegistry.externalAssets(player));
                report.put("blocked_history", java.util.List.of("live_forge", "live_kube", "disk_only_kube"));
            } finally {
                restore(forge, originalForge); restore(kube, originalKube); files.save(player);
            }
            report.put("stage", "restored_actual_owner");
            require(bridge.legacyWalletOnlyScope(player), "Restored baseline must be readable");
            BridgeRegistry.externalAssets(player).run();
            var after = files.read(player.getUUID());
            for (String key : new String[] {"Inventory", "EnderItems", "XpLevel", "XpP", "XpTotal", "ForgeData", "KubeJSPersistentData"}) {
                require(java.util.Objects.equals(baseline.get(key), after.get(key)), "Owner assets changed: " + key);
            }
            report.put("assets_preserved", true); report.put("restored_rhino_clear", true);
        } catch (Throwable error) {
            report.put("error", error.toString()); log.error("SAODG_LEGACY_WALLET_FENCE_FAILED", error);
        } finally {
            if (actor != null) {
                try {
                    var server = event.getServer();
                    if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); }
                    require(!BridgeRegistry.bind(server).legacyWalletOnlyScope(actor.player()), "Logged-out actor must not provide scope evidence");
                    report.put("actor_removed", true);
                } catch (Throwable error) { report.put("cleanup_error", error.toString()); log.error("Private actor cleanup failed", error); }
                finally { actor.channel().finishAndReleaseAll(); }
            }
            report.put("passed", !report.containsKey("error") && !report.containsKey("cleanup_error"));
            try {
                var path = Path.of("legacy-wallet-fence-probe-" + UUID.randomUUID() + ".json");
                Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
                log.info("SAODG_LEGACY_WALLET_FENCE_RESULT {} {}", path, report);
            } catch (Exception error) { log.error("Private report write failed", error); }
        }
    }
    private static void receipt(CompoundTag root) {
        var persisted = root.getCompound("PlayerPersisted"); persisted.putString("sao_market_receipt_v2", "private-fence-probe"); root.put("PlayerPersisted", persisted);
    }
    private static void restore(CompoundTag target, CompoundTag original) {
        for (String key : new HashSet<>(target.getAllKeys())) { target.remove(key); }
        target.merge(original);
    }
    private static void blocked(Runnable query) {
        try { query.run(); throw new IllegalStateException("Historical market ownership was incorrectly cleared"); }
        catch (IllegalStateException rejected) { require("saodg.external_assets.unavailable".equals(rejected.getMessage()), "Expected precise owner-unavailable rejection: " + rejected); }
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
