package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.SaodgConfig;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Re-login the exact successfully paid actor from the previous actual-kill process, without rebuilding its assets. */
final class NativeExperienceRestartProbe {
    private int ticks;
    private boolean done;
    NativeExperienceRestartProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packNativeXpRestartAcceptance") || ++ticks < 40) { return; }
        done = true; var report = new LinkedHashMap<String, Object>(); NativeOwnerProbe.Actor actor = null;
        var log = LoggerFactory.getLogger("SAODG-Native-XP-Restart");
        try {
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            var server = event.getServer(); var runtime = InstanceService.require(server);
            require(server.getPlayerList().getPlayerCount() == 0 && runtime.runs().isEmpty()
                    && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE), "No real players, runs or occupied slots allowed");
            require(SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER && !SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get()
                    && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get(), "Formal gates must remain closed");
            var source = Path.of("native-xp-pipeline-probe-844d5d06-b8a6-4620-b441-d2733794a16a.json");
            require(!Files.isSymbolicLink(source) && Files.size(source) < 65536, "Unsupported source report");
            byte[] bytes = Files.readAllBytes(source);
            require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals("96a55e9ef9d0f1851fbd8c6d3b13c893521ea6243862372387780a9b713e3b10"), "Actual prior-process evidence changed");
            var prior = JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            require(prior.get("passed").getAsBoolean() && prior.get("xp_after").getAsInt() == 13, "Prior actual-kill pipeline must have passed");
            UUID playerId = UUID.fromString(prior.get("actor").getAsString()), request = UUID.fromString(prior.get("request").getAsString());
            var service = runtime.nativeExperience();
            require(runtime.nativeExperienceAvailable() && service != null && service.ownerAvailable(), "Production XP owner/journal unavailable after restart");
            var entry = service.entry(request);
            require(entry != null && entry.state == NativeExperienceRecord.State.CONFIRMED && entry.amount == 13 && entry.expectedXp == 13
                    && entry.player.equals(playerId) && entry.run.toString().equals(prior.get("run").getAsString())
                    && entry.enemy.toString().equals(prior.get("enemy").getAsString()) && entry.owner.equals(service.owner()), "The real production outbox must reload the same paid operation");
            var operation = entry.save().copy(); var saves = PlayerSaveBarrier.nativeFiles(server); var baseline = saves.read(playerId);
            require(baseline != null && baseline.hasUUID("UUID") && baseline.getUUID("UUID").equals(playerId)
                    && baseline.getCompound("ForgeData").getCompound("SaoProgress").getInt("xp") == 13, "The original player file must already contain the real paid XP");
            var inventory = baseline.getList("Inventory", Tag.TAG_COMPOUND).copy(); var growth = own(baseline.getCompound("ForgeData"));
            int wallet = baseline.getCompound("KubeJSPersistentData").getCompound("PlayerPersisted").getInt("sao_kol_balance");
            actor = NativeOwnerProbe.prepareActor(server, playerId, "dg_xp_pipeline");
            server.getPlayerList().placeNewPlayer(actor.connection(), actor.player()); var player = actor.player();
            require(!player.hasPermissions(2) && player.getPersistentData().getCompound("SaoProgress").getInt("xp") == 13
                    && player.getInventory().save(new ListTag()).equals(inventory), "Actual PlayerList login must load prior XP and full inventory");
            require(service.pending(playerId) == 0 && service.pendingEntries(playerId).isEmpty(), "A confirmed operation cannot become pending again");
            for (int index = 0; index < 10; index++) {
                var result = service.claim(player, request);
                require(result.confirmed() && result.reason().equals("saodg.native_xp.already")
                        && player.getPersistentData().getCompound("SaoProgress").getInt("xp") == 13, "Repeated post-restart claims cannot issue XP again");
            }
            saves.save(player); var after = saves.read(playerId);
            require(after != null && after.getCompound("ForgeData").getCompound("SaoProgress").getInt("xp") == 13
                    && after.getList("Inventory", Tag.TAG_COMPOUND).equals(inventory) && own(after.getCompound("ForgeData")).equals(growth)
                    && after.getCompound("KubeJSPersistentData").getCompound("PlayerPersisted").getInt("sao_kol_balance") == wallet, "Actual save/read-back must preserve paid XP, full inventory, dungeon progress and wallet");
            var stored = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/native_xp")
                    .resolve(request.toString().substring(0, 2)).resolve(request + ".nbt")).load();
            require(operation.equals(entry.save()) && operation.equals(NativeExperienceRecord.load(stored).save()), "Original operation/commit identity must remain unchanged");
            report.put("actor", playerId.toString()); report.put("request", request.toString()); report.put("run", entry.run.toString());
            report.put("commit", entry.commit.toString()); report.put("reloaded_state", entry.state.name()); report.put("xp_before", 13); report.put("xp_after", 13);
            report.put("duplicate_claims_already", 10); report.put("real_player_file_confirmed", true); report.put("inventory_wallet_and_dungeon_preserved", true);
            report.put("original_operation_preserved", true); report.put("pending", service.pending(playerId));
        } catch (Throwable error) { report.put("error", error.toString()); log.error("SAODG_NATIVE_XP_RESTART_FAILED", error); }
        finally {
            if (actor != null) {
                try { if (event.getServer().getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { event.getServer().getPlayerList().remove(actor.player()); } }
                catch (Throwable error) { report.put("cleanup_error", error.toString()); }
                finally { actor.channel().finishAndReleaseAll(); }
            }
            report.put("passed", !report.containsKey("error") && !report.containsKey("cleanup_error"));
            try {
                var output = Path.of("native-xp-restart-probe-" + UUID.randomUUID() + ".json");
                Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
                log.info("SAODG_NATIVE_XP_RESTART_RESULT {} {}", output, report);
            } catch (Exception error) { log.error("Private report write failed", error); }
        }
    }
    private static CompoundTag own(CompoundTag forge) { return forge.getCompound("PlayerPersisted").getCompound("saodg").copy(); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
