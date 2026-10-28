package cn.saodg.packtest;

import cn.saodg.api.AdmissionPolicy;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.reward.ConfirmedFact;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.integration.ftb.FtbQuestReceiver;
import cn.saodg.integration.kubejs.BridgeRegistry;
import com.google.gson.GsonBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** One private startup combines real namespace reads, admin diagnostics and retained-receiver revocation. */
final class BindingAssetProbe {
    private int ticks; private long generation; private boolean done;
    private FtbQuestReceiver previous;
    private final Map<String, Object> report = new LinkedHashMap<>();
    BindingAssetProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packBindingAssetAcceptance") || ++ticks < 40) { return; }
        var server = event.getServer();
        try {
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            require(InstanceService.require(server).runs().isEmpty() && server.getPlayerList().getPlayerCount() == 0, "Private probe requires no real players or runs");
            if (!BridgeRegistry.factsReady(server)) { require(ticks < 1200, "FTB bridge never became ready"); return; }
            long current = Long.parseLong(BridgeRegistry.health(server).get("generation"));
            if (previous == null) {
                checkHistory(server); previous = receiver(server); generation = current;
                report.put("before_generation", generation);
                LoggerFactory.getLogger("SAODG-Binding-Asset-Probe").info("SAODG_BINDING_ASSET_READY_RELOAD {}", report); return;
            }
            if (current == generation) { require(ticks < 6000, "Expected controlled reload did not occur"); return; }
            UUID player = UUID.randomUUID(); int rejected = 0;
            var request = new AdmissionPolicy.Request(UUID.randomUUID(), 0, "saodg:ruins_01", "trial", List.of(player));
            var fact = new ConfirmedFact(UUID.randomUUID(), "saodg:reward_committed", UUID.randomUUID(), player, Map.of(), false, 0);
            for (Checked action : List.<Checked>of(previous::route, () -> previous.team(player), () -> previous.personalSummary(player),
                    () -> previous.checkAdmission(request), () -> previous.acceptFact(fact))) {
                try { action.run(); throw new AssertionError("Retained receiver remained usable after reload"); }
                catch (IllegalStateException expired) { require("saodg.integration.stale_binding".equals(expired.getMessage()), "Expected precise binding rejection"); rejected++; }
            }
            require(!receiver(server).route().isEmpty(), "New current receiver must still work");
            report.put("after_generation", current); report.put("old_receiver_methods_rejected", rejected); report.put("new_receiver_readable", true);
            finish(null);
        } catch (Throwable failure) { finish(failure); }
    }
    private void checkHistory(MinecraftServer server) throws Exception {
        NativeOwnerProbe.Actor actor = NativeOwnerProbe.prepareActor(server, "dg_asset_probe");
        try {
            server.getPlayerList().placeNewPlayer(actor.connection(), actor.player()); var player = actor.player();
            var probe = Class.forName("cn.saodg.integration.kubejs.ExternalAssetHistory").getDeclaredMethod("required", ServerPlayer.class); probe.setAccessible(true);
            var kube = (CompoundTag) player.getClass().getMethod("kjs$getPersistentData").invoke(player);
            var originalForge = player.getPersistentData().copy(); var originalKube = kube.copy();
            try {
                require(Boolean.FALSE.equals(probe.invoke(null, player)), "Clean actor must not require owner history; a broken reader cannot pass positive cases");
                var persisted = player.getPersistentData().getCompound("PlayerPersisted"); persisted.putString("sao_market_receipt_v2", "private-probe");
                player.getPersistentData().put("PlayerPersisted", persisted);
                require(Boolean.TRUE.equals(probe.invoke(null, player)), "Live Forge receipt requires owner fence");
                player.getPersistentData().getCompound("PlayerPersisted").remove("sao_market_receipt_v2");
                var scriptData = kube.getCompound("PlayerPersisted"); scriptData.putString("sao_market_receipt_v2", "private-probe"); kube.put("PlayerPersisted", scriptData);
                require(Boolean.TRUE.equals(probe.invoke(null, player)), "Actual live Kube root requires owner fence");
                PlayerSaveBarrier.nativeFiles(server).save(player); scriptData.remove("sao_market_receipt_v2");
                require(Boolean.TRUE.equals(probe.invoke(null, player)), "Retained disk-only Kube receipt still requires owner fence");
                require(server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "saodg admin member dg_asset_probe") == 1, "Real admin diagnostic command must execute");
                var admin = server.getCommands().getDispatcher().getRoot().getChild("saodg").getChild("admin");
                require(!admin.canUse(server.createCommandSourceStack().withPermission(0)), "Ordinary sources must not access member diagnostics");
                report.put("namespace_history_cases", List.of("clean_false", "live_forge_true", "live_kube_true", "disk_only_kube_true"));
                report.put("admin_member_command", true); report.put("actor", player.getUUID().toString());
            } finally {
                player.getPersistentData().merge(originalForge);
                player.getPersistentData().getCompound("PlayerPersisted").remove("sao_market_receipt_v2");
                for (String key : new HashSet<>(kube.getAllKeys())) { kube.remove(key); } kube.merge(originalKube);
                PlayerSaveBarrier.nativeFiles(server).save(player);
            }
        } finally {
            try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
            finally { actor.channel().finishAndReleaseAll(); }
        }
    }
    private static FtbQuestReceiver receiver(MinecraftServer server) throws Exception {
        var method = BridgeRegistry.class.getDeclaredMethod("state", MinecraftServer.class); method.setAccessible(true); Object state = method.invoke(null, server);
        var field = state.getClass().getDeclaredField("audience"); field.setAccessible(true); return (FtbQuestReceiver) field.get(state);
    }
    private void finish(Throwable error) {
        done = true; report.put("passed", error == null); var log = LoggerFactory.getLogger("SAODG-Binding-Asset-Probe");
        if (error != null) { report.put("error", error.toString()); log.error("SAODG_BINDING_ASSET_FAILED", error); }
        try { var path = Path.of("binding-asset-probe-" + UUID.randomUUID() + ".json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW); log.info("SAODG_BINDING_ASSET_RESULT {} {}", path, report); }
        catch (Exception failure) { log.error("Private report write failed", failure); }
    }
    @FunctionalInterface private interface Checked { Object run() throws Exception; }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
