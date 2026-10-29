package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import com.google.gson.GsonBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/** Re-login only the fixed disposable actors belonging to an explicitly selected interrupted trial. */
final class NativeDualRecoveryProbe {
    private static final Map<String, UUID> ACTORS = Map.of(
            "dg_dual_a0", UUID.fromString("d9fa0e7c-1db4-4198-8aaa-bacc7d625ddf"),
            "dg_dual_a1", UUID.fromString("de52aae3-623e-45e9-94dd-d677716b4fa6"),
            "dg_dual_b0", UUID.fromString("e2ece7fa-ab6d-4694-8bd9-e0fd5b24a2d0"),
            "dg_dual_b1", UUID.fromString("a1f0d0c9-e0f5-4aea-b25f-8dc3c821eeb5"));
    private static final UUID INTERRUPTED_RUN = UUID.fromString("df65c463-3a47-4083-9d93-135091f73606");
    private static final UUID CRYSTAL_RUN = UUID.fromString("ba19b52d-c38c-44bd-a024-51fcddee274d");
    private static final UUID CRYSTAL_QUARANTINE = UUID.fromString("f99ebe03-0e35-4e73-822a-063b6b01c318");
    private static final Map<String, UUID> CRYSTAL_ACTORS = Map.of(
            "dg_dual_a0", UUID.fromString("dc0d6305-a9e1-437d-8eac-9d14d3b7fa89"),
            "dg_dual_a1", UUID.fromString("2c54cead-ee69-4ff4-8d12-648871da25d6"),
            "dg_dual_b0", UUID.fromString("e9e995cc-fd3b-4469-896f-c66c824beead"),
            "dg_dual_b1", UUID.fromString("3bd04084-0a5c-48de-9718-1d6f8c301b72"));
    private static final UUID RETAINED_INTERRUPTED_RUN = UUID.fromString("8046219f-5eda-451f-9f58-9e3a6b28828d");
    private static final UUID ICE_MATRIX_INTERRUPTED_RUN = UUID.fromString("6c0141d4-ef48-4da0-af42-224a6e95eac7");
    private static final Map<String, UUID> ICE_MATRIX_ACTORS = Map.of(
            "dg_dual_b0", UUID.fromString("90ed83f8-a486-4cdd-999b-81373e58c957"),
            "dg_dual_b1", UUID.fromString("dca96d21-3574-4c1f-86dc-190755076b37"));
    private static final Map<String, UUID> RETAINED_ACTORS = Map.of(
            "dg_dual_a0", UUID.fromString("00ea8004-d175-41db-a041-25ca7da3224c"),
            "dg_dual_a1", UUID.fromString("309deb7f-4362-437d-b38c-0519cdb3899b"),
            "dg_dual_b0", UUID.fromString("cfef9688-f86d-4189-b982-c6a03b8bffa2"),
            "dg_dual_b1", UUID.fromString("7a109c2a-9218-4a34-94f0-f0b8d76fd816"));
    private static Boolean completed;
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final Map<UUID, CompoundTag> before = new HashMap<>();
    private final Map<UUID, Integer> pendingXp = new HashMap<>();
    private NativeTrialProbe connections;
    private CompoundTag quarantineBefore;
    private CompoundTag nativeQuarantineBefore;
    private static final UUID NATIVE_QUARANTINE = UUID.fromString("eb23c3d7-3a8f-4289-83ca-5e605a5ce715");
    private int ticks, since;
    private boolean done;

    NativeDualRecoveryProbe() {
        if (Boolean.getBoolean("saodg.packNativeDualRecoveryAcceptance")) { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    }

    static boolean ready() { return Boolean.TRUE.equals(completed); }

    static UUID retainedRunId() {
        String scenario = System.getProperty("saodg.packNativeDualRecoveryScenario", "interrupted_b4b93a3");
        return scenario.equals("crystal_quarantine_04134") || scenario.equals("retained_interrupted_0dd2874") || scenario.equals("ice_matrix_interrupted_19ec8b6") || scenario.equals("party_size_failed_472c509") || scenario.equals("native_roster_failed_95a58f3") ? CRYSTAL_QUARANTINE : null;
    }
    static Set<UUID> retainedRunIds() {
        if (System.getProperty("saodg.packNativeDualRecoveryScenario", "").equals("native_roster_failed_95a58f3")) { return Set.of(CRYSTAL_QUARANTINE, NATIVE_QUARANTINE); }
        return retainedRunId() == null ? Set.of() : Set.of(retainedRunId());
    }

    private void verifyQuarantine(InstanceService runtime) {
        if (quarantineBefore == null) { return; }
        var retained = runtime.run(CRYSTAL_QUARANTINE);
        require(retained != null && retained.record.save().equals(quarantineBefore)
                && runtime.slots().get(retained.record.slot).state() == SlotAllocator.State.QUARANTINED, "Existing quarantine record or lease changed during return recovery");
        if (nativeQuarantineBefore != null) {
            var nativeRun = runtime.run(NATIVE_QUARANTINE);
            require(nativeRun != null && nativeRun.record.save().equals(nativeQuarantineBefore)
                    && runtime.slots().get(1).state() == SlotAllocator.State.QUARANTINED, "Failed native run and its unresolved equipment must remain preserved");
        }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            if (connections == null) {
                require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
                require(server.getPlayerList().getPlayerCount() == 0 && runtime.healthy() && runtime.nativeExperienceAvailable()
                        && !SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get() && !SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get()
                        && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && !SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get()
                        && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER, "Recovery requires an empty private server and unchanged gates");
                String scenario = System.getProperty("saodg.packNativeDualRecoveryScenario", "interrupted_b4b93a3");
                boolean partySizeFailure = scenario.equals("party_size_failed_472c509");
                boolean nativeRosterFailure = scenario.equals("native_roster_failed_95a58f3");
                boolean iceMatrix = scenario.equals("ice_matrix_interrupted_19ec8b6") || partySizeFailure || nativeRosterFailure;
                require(scenario.equals("interrupted_b4b93a3") || scenario.equals("crystal_quarantine_04134") || scenario.equals("retained_interrupted_0dd2874") || iceMatrix, "Unknown recovery scenario");
                boolean retainedInterrupted = scenario.equals("retained_interrupted_0dd2874") || iceMatrix;
                UUID interrupted = iceMatrix ? ICE_MATRIX_INTERRUPTED_RUN : retainedInterrupted ? RETAINED_INTERRUPTED_RUN : retainedRunId() == null ? INTERRUPTED_RUN : CRYSTAL_RUN;
                var actors = iceMatrix ? ICE_MATRIX_ACTORS : retainedInterrupted ? RETAINED_ACTORS : retainedRunId() == null ? ACTORS : CRYSTAL_ACTORS;
                var failedPartySlots = Map.of(UUID.fromString("7f967d2c-555a-41b8-89c3-e96b53dcf083"), 1,
                        UUID.fromString("f504a3ab-ccfe-477f-ac5a-2cfe2c77dae1"), 2);
                require(runtime.runs().stream().allMatch(run -> run.record.id.equals(interrupted) || retainedRunIds().contains(run.record.id)
                        || partySizeFailure && Objects.equals(failedPartySlots.get(run.record.id), run.record.slot)
                        && run.record.phase == cn.saodg.domain.run.RunPhase.CLEANING && run.record.reason.equals("server_restart")),
                        "Only the selected interrupted runs and fixed protected quarantine may exist");
                if (partySizeFailure) { report.put("selected_failed_party_cleanup", failedPartySlots); }
                if (retainedRunId() != null) {
                    var retained = runtime.run(CRYSTAL_QUARANTINE);
                    require(retained != null && retained.record.slot == 0 && retained.record.reason.equals("preflight_foreign_content")
                            && runtime.slots().get(0).state() == SlotAllocator.State.QUARANTINED, "Known quarantine must already exist and remain protected");
                    quarantineBefore = retained.record.save();
                    if (nativeRosterFailure) {
                        var nativeRun = runtime.run(NATIVE_QUARANTINE);
                        require(nativeRun != null && nativeRun.record.slot == 1 && nativeRun.record.reason.equals("preflight_foreign_content")
                                && runtime.slots().get(1).state() == SlotAllocator.State.QUARANTINED, "Only the exact failed native fixture quarantine may be retained");
                        nativeQuarantineBefore = nativeRun.record.save(); report.put("native_failed_quarantine_preserved", NATIVE_QUARANTINE);
                    }
                }
                int expectedReturns = 2;
                if (retainedInterrupted) {
                    expectedReturns = 0; var diskSaves = PlayerSaveBarrier.nativeFiles(server);
                    for (UUID id : actors.values()) {
                        var disk = diskSaves.read(id); require(disk != null, "Known actor file missing before recovery");
                        var own = disk.getCompound("ForgeData").getCompound("PlayerPersisted").getCompound("saodg");
                        if (own.hasUUID("active_run")) {
                            require(own.getUUID("active_run").equals(interrupted) && own.contains("return_location", Tag.TAG_COMPOUND), "Unexpected actor return ownership");
                            expectedReturns++;
                        } else { require(!own.contains("return_location"), "Return location without active run"); }
                    }
                    require(expectedReturns == 0 || expectedReturns == 2, "Selected fixture expects zero or both second-party returns");
                }
                require(runtime.pendingReturns() == expectedReturns, "World return markers do not match the selected actors' saved state");
                report.put("initial_pending_returns", expectedReturns);
                report.put("scenario", scenario); report.put("initial_status", runtime.status()); report.put("actors", actors);
                connections = new NativeTrialProbe(false); var saves = PlayerSaveBarrier.nativeFiles(server);
                for (var entry : actors.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                    var baseline = saves.read(entry.getValue());
                    require(baseline != null && baseline.hasUUID("UUID") && baseline.getUUID("UUID").equals(entry.getValue()), "Known disposable actor file missing or mismatched");
                    before.put(entry.getValue(), baseline.copy()); pendingXp.put(entry.getValue(), runtime.nativeExperience().pending(entry.getValue()));
                    var actor = NativeOwnerProbe.prepareActor(server, entry.getValue(), entry.getKey()); connections.actors.add(actor);
                    var own = baseline.getCompound("ForgeData").getCompound("PlayerPersisted").getCompound("saodg");
                    var expected = own.contains("return_location", Tag.TAG_COMPOUND) ? ReturnLocation.load(own.getCompound("return_location")).safeDestination(server) : null;
                    server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
                    require(actor.player().level() == server.overworld() && runtime.runForPlayer(entry.getValue()) == null, "Production login did not restore known actor to the outside world");
                    if (expected != null) { require(actor.player().level().dimension().equals(expected.dimension())
                            && actor.player().position().distanceToSqr(expected.x(), expected.y(), expected.z()) < .01
                            && actor.player().gameMode.getGameModeForPlayer() == expected.gameMode(), "Production return did not restore the saved destination and mode"); }
                    require(!actor.player().level().dimension().equals(InstanceServiceDimension.KEY), "Recovered actor remained inside an instance");
                }
                require(runtime.pendingReturns() == 0, "Actual logins must clear both persisted return markers");
                report.put("actual_logins_and_returns", true); since = server.getTickCount(); return;
            }
            require(server.getTickCount() - since < 2400, "Production restart cleanup timed out");
            verifyQuarantine(runtime);
            connections.drivePlayers(server);
            for (var actor : connections.actors) { require(server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player(), "Recovery actor disconnected"); }
            if (runtime.runs().stream().anyMatch(run -> !retainedRunIds().contains(run.record.id))
                    || runtime.slots().values().stream().anyMatch(lease -> lease.state() != SlotAllocator.State.FREE && !retainedRunIds().contains(lease.runId()))) { return; }
            var saves = PlayerSaveBarrier.nativeFiles(server); var amounts = new LinkedHashMap<String, Object>();
            for (var actor : connections.actors) {
                var player = actor.player(); var baseline = before.get(player.getUUID()); saves.save(player); var after = saves.read(player.getUUID());
                require(after != null && player.level() == server.overworld() && runtime.runForPlayer(player.getUUID()) == null
                        && after.getString("Dimension").equals("minecraft:overworld"), "Recovered return was not saved to the actual player file");
                require(player.getInventory().save(new ListTag()).equals(baseline.getList("Inventory", Tag.TAG_COMPOUND))
                        && after.getList("Inventory", Tag.TAG_COMPOUND).equals(baseline.getList("Inventory", Tag.TAG_COMPOUND))
                        && after.getList("EnderItems", Tag.TAG_COMPOUND).equals(baseline.getList("EnderItems", Tag.TAG_COMPOUND))
                        && growth(after).equals(growth(baseline)) && wallet(after) == wallet(baseline), "Production recovery changed inventory, ender inventory, dungeon growth or wallet");
                int oldXp = xp(baseline), newXp = xp(after);
                require(pendingXp.get(player.getUUID()) != 0 || oldXp == newXp, "Confirmed XP changed across recovery");
                require(runtime.nativeExperience().pending(player.getUUID()) == 0, "Native XP remains pending after recovery");
                amounts.put(player.getUUID().toString(), Map.of("before", oldXp, "after", newXp, "pending_before", pendingXp.get(player.getUUID())));
            }
            require(runtime.pendingReturns() == 0, "Offline return markers reappeared after cleanup");
            report.put("native_xp", amounts); report.put("assets_and_growth_preserved", true);
            report.put("production_restart_cleanup_complete", true);
            if (quarantineBefore != null) { report.put("existing_quarantine_record_preserved", true); }
            report.put("final_status", runtime.status()); finish(server, true);
        } catch (Throwable error) {
            report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Native-Dual-Recovery").error("SAODG_NATIVE_DUAL_RECOVERY_FAILED", error); finish(server, false);
        }
    }

    private void finish(MinecraftServer server, boolean passed) {
        if (done) { return; } done = true;
        if (connections != null) { connections.closeActors(server); report.put("connection", connections.report); }
        completed = passed && (connections == null || !connections.report.containsKey("cleanup_error")); report.put("passed", completed);
        try {
            var file = Path.of("native-dual-recovery-probe-" + UUID.randomUUID() + ".json");
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-Dual-Recovery").info("SAODG_NATIVE_DUAL_RECOVERY_RESULT {} {}", file, report);
        } catch (Exception error) { completed = false; LoggerFactory.getLogger("SAODG-Native-Dual-Recovery").error("Private recovery report write failed", error); }
    }

    private static int xp(CompoundTag player) { return player.getCompound("ForgeData").getCompound("SaoProgress").getInt("xp"); }
    private static int wallet(CompoundTag player) { return player.getCompound("KubeJSPersistentData").getCompound("PlayerPersisted").getInt("sao_kol_balance"); }
    private static CompoundTag growth(CompoundTag player) {
        var own = player.getCompound("ForgeData").getCompound("PlayerPersisted").getCompound("saodg").copy();
        own.remove("active_run"); own.remove("return_location"); return own;
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
